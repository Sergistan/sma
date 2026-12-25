package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.PostMapper;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.common.entity.User;
import com.utochkin.kafkaproducerforsma.outbox.OutboxService;
import com.utochkin.kafkaproducerforsma.repository.PostRepository;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Сервис постов: CRUD, лента подписок, картинки в объектном хранилище
 * (через ImageStorageService). События о постах пишутся в outbox в той же
 * транзакции — их доставкой в Kafka занимается KafkaOutboxRelay.
 * Presigned-ссылки на картинки не хранятся: они протухают, поэтому при
 * каждой выдаче поста генерируется свежая (подпись HMAC локальная, без
 * сетевого вызова — операция дешёвая).
 * <p>
 * Кэш обновляется и сбрасывается при возврате метода — до коммита:
 * откат транзакции после успешного метода оставил бы в Redis новое
 * значение до конца TTL (мизерная вероятность, задокументированная
 * цена @CachePut/@CacheEvict).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class PostServiceImpl implements PostService {

    private final PostMapper postMapper;
    private final PostRepository postRepository;
    // Хранение картинок инкапсулировано в отдельном сервисе.
    private final ImageStorageService imageStorageService;
    // Событие коммитится атомарно с постом (outbox), его шлёт релей.
    private final OutboxService outboxService;
    // Общая проверка прав администратора (одна на User/Chat/Post сервисы).
    private final AdminAccessChecker adminAccessChecker;
    // Текущий аутентифицированный пользователь (общий компонент сервисов).
    private final CurrentUserProvider currentUserProvider;

    // Топик уведомлений о постах (sma.kafka.topic-notification-user).
    @Value("${sma.kafka.topic-notification-user}")
    private String topicNotification;

    // Создание поста: автор — владелец токена, картинка (если есть) — в хранилище.
    @Override
    public PostResponse createPost(PostRequest request, MultipartFile file) {
        Post createdPost = postMapper.toEntity(request);
        // Автором поста может быть только владелец токена, а не отправитель запроса:
        // имя аутентифицированного пользователя берём из контекста security.
        User author = currentUserProvider.currentUser();
        createdPost.setImageName(resolveImageName(file));
        createdPost.setUser(author);
        postRepository.save(createdPost);
        log.info("Пост id={} создан пользователем id={}", createdPost.getId(), author.getId());
        return publishPostEvent(author, createdPost);
    }

    // Чтение поста по id; результат кэшируется в Redis на 1 час.
    // Кэш живёт меньше срока presigned-ссылки (7 дней) — протухание исключено.
    @Transactional(readOnly = true)
    @Cacheable(value = "PostService::getPost", key = "#postId")
    @Override
    public PostResponse getPost(Long postId) {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        return toResponseWithFreshLink(post);
    }

    // Изменение поста (только автор): с новым файлом картинка заменяется,
    // без файла — сохраняется прежняя (правка текста не стирает изображение).
    // created_at — дата создания и при правке не сбрасывается (mapper.update
    // его игнорирует), иначе пост «прыгал» бы в начало ленты. Сущность
    // managed — правки закоммитит dirty checking, явного save нет.
    @CachePut(value = "PostService::getPost", key = "#postId")
    @Override
    public PostResponse updatePost(Long postId, PostRequest request, MultipartFile file) {
        Post post = requireOwnedPost(postId);

        String newImageName = resolveImageName(file);
        String oldImageName = post.getImageName();
        if (newImageName == null) {
            newImageName = oldImageName;
        }

        postMapper.update(post, request);
        post.setImageName(newImageName);

        // Старая картинка удаляется из хранилища только при замене на новую —
        // и только после коммита: откат оставил бы пост с битой ссылкой.
        if (oldImageName != null && !oldImageName.equals(newImageName)) {
            deleteImageAfterCommit(oldImageName);
        }

        return publishPostEvent(post.getUser(), post);
    }

    // Удаление поста (только автора) вместе с картинкой; кэш сбрасывается.
    @CacheEvict(value = "PostService::getPost", key = "#postId")
    @Override
    public Long deletePost(Long postId) {
        Post post = requireOwnedPost(postId);
        postRepository.delete(post);
        // Картинка удаляется после коммита: откат транзакции после удаления
        // оставил бы пост со ссылкой на уже удалённый файл. Худший исход
        // при сбое после коммита — «сирота» в хранилище, это лучше битой
        // ссылки.
        if (post.getImageName() != null) {
            deleteImageAfterCommit(post.getImageName());
        }
        log.info("Пост id={} удалён", post.getId());
        return post.getId();
    }

    // Лента активности: собственные посты + посты авторов, на которых подписан
    // текущий пользователь.
    @Transactional(readOnly = true)
    @Override
    public List<PostResponse> getFeed(Pageable pageable) {
        User user = currentUserProvider.currentUser();
        Page<Post> posts = postRepository.getLastPostsFollowers(user.getId(), pageable);
        return posts.getContent().stream()
                .map(this::toResponseWithFreshLink)
                .toList();
    }

    // Все посты всех пользователей (только администратор), постранично.
    @Transactional(readOnly = true)
    @Override
    public List<PostResponse> getAllPosts(Pageable pageable) {
        adminAccessChecker.checkAdminAccess();
        return postRepository.findAll(pageable).getContent().stream()
                .map(this::toResponseWithFreshLink)
                .toList();
    }

    // Пост может менять/удалять только его автор: возвращает пост после
    // проверки. Сравнение по id: пользователь и так загружен провайдером,
    // а идентичность по id устойчивее совпадения имён. user_id поста
    // nullable (FK ON DELETE SET NULL): пост-сирота не принадлежит никому.
    private Post requireOwnedPost(Long postId) {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        User currentUser = currentUserProvider.currentUser();
        if (post.getUser() == null || !post.getUser().getId().equals(currentUser.getId())) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
        return post;
    }

    // Загружает картинку в хранилище и возвращает её имя; null — если файла нет.
    private String resolveImageName(MultipartFile file) {
        if (file == null) {
            return null;
        }
        String fileName = imageStorageService.uploadImage(file);
        // Если транзакция откатится после загрузки — картинка останется
        // «сиротой» в RustFS; чистим её в afterCompletion.
        registerImageCleanupOnRollback(fileName);
        return fileName;
    }

    // Ответ клиенту + событие в outbox (той же транзакцией, что и пост):
    // событие уходит в Kafka (для письма), ответ — в тело HTTP и в кэш.
    private PostResponse publishPostEvent(User author, Post post) {
        String imageLink = presignedUrlOrNull(post.getImageName());

        PostCreatedOrChangeEvent event = postMapper.toEvent(post);
        event.setImageLink(imageLink);
        outboxService.append(topicNotification, author.getId(), event);

        PostResponse response = postMapper.toResponse(post);
        response.setImageLink(imageLink);
        return response;
    }

    // Ответ по посту со свежей presigned-ссылкой: имя объекта в RustFS —
    // единственный источник правды, ссылка протухает и не хранится в БД.
    private PostResponse toResponseWithFreshLink(Post post) {
        PostResponse response = postMapper.toResponse(post);
        response.setImageLink(presignedUrlOrNull(post.getImageName()));
        return response;
    }

    // Пост без картинки (imageName == null) не ходит в хранилище за ссылкой.
    private String presignedUrlOrNull(String imageName) {
        return imageName != null ? imageStorageService.getPresignedUrl(imageName) : null;
    }

    // Компенсация «сироты» в хранилище: картинка загружается ДО коммита
    // транзакции, и откат оставил бы её в RustFS навсегда. afterCompletion
    // вызывается в любом финале транзакции — удаляем файл только при откате.
    // Spring сам ловит исключения из afterCompletion, но пишет общий безымянный
    // лог; свой try/catch добавляет имя файла и бизнес-контекст.
    //
    // Проверка isSynchronizationActive() отвечает на вопрос «есть ли сейчас
    // транзакция, к которой можно прицепить хук afterCompletion». Транзакции
    // нет (в юнит-тестах сервис создают напрямую, минуя Spring-прокси)
    // → отката не будет → условие «транзакция откатилась» никогда не
    // наступит → компенсировать нечего, поэтому выходим сразу.
    // Удалять файл здесь нельзя: он только что загружен (resolveImageName)
    // и через пару строк будет привязан к посту — пост остался бы со
    // ссылкой на несуществующий объект. То есть здесь действие УСЛОВНОЕ
    // (удалять, только если откат) — в отличие от deleteImageAfterCommit.
    private void registerImageCleanupOnRollback(String fileName) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            // Финал транзакции при откате: картинка удаляется из хранилища
            // только если коммита не было — иначе пост остался бы со ссылкой
            // на уже удалённый объект.
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    try {
                        imageStorageService.deleteImage(fileName);
                    } catch (Exception e) {
                        log.error("Картинка {} не удалена при откате транзакции — «сирота» в хранилище", fileName, e);
                    }
                }
            }
        });
    }

    // Зеркало registerImageCleanupOnRollback: старая картинка удаляется из
    // хранилища только ПОСЛЕ успешного коммита — откат транзакции не должен
    // оставлять пост со ссылкой на уже удалённый файл. Spring сам глотает
    // исключения из afterCompletion и пишет общий лог; свой try/catch
    // добавляет имя файла и смысл — иначе «сирота» осталась бы безымянной.
    //
    // Здесь действие БЕЗУСЛОВНОЕ (файл обязан исчезнуть из хранилища):
    // от транзакции зависит только момент удаления, а не сам факт. Поэтому
    // при отсутствии транзакции (юнит-тесты) удаляем сразу — «после коммита»
    // не наступит никогда, и старая картинка осиротела бы в RustFS навсегда.
    // Откат, наоборот, удаление отменяет: пост ещё ссылается на файл.
    private void deleteImageAfterCommit(String fileName) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            imageStorageService.deleteImage(fileName);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            // Финал транзакции после коммита: картинка удаляется из хранилища
            // только если изменения зафиксированы — при откате пост ещё
            // ссылается на файл.
            @Override
            public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_COMMITTED) {
                    try {
                        imageStorageService.deleteImage(fileName);
                    } catch (Exception e) {
                        log.error("Картинка {} не удалена после коммита — «сирота» в хранилище", fileName, e);
                    }
                }
            }
        });
    }
}
