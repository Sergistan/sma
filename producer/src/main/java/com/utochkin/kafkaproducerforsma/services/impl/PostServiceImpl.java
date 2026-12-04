package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.PostMapper;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.outbox.OutboxService;
import com.utochkin.kafkaproducerforsma.repository.PostRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.SecurityUtils;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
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
 */
@Service
@RequiredArgsConstructor
@Transactional
public class PostServiceImpl implements PostService {

    private final PostMapper postMapper;
    private final PostRepository postRepository;
    private final UserRepository userRepository;
    // Хранение картинок инкапсулировано в отдельном сервисе.
    private final ImageStorageService imageStorageService;
    // Outbox: событие коммитится атомарно с постом, шлёт его релей.
    private final OutboxService outboxService;

    // Топик уведомлений о постах (sma.kafka.topic-notification-user).
    @Value("${sma.kafka.topic-notification-user}")
    private String topicNotification;

    // Создание поста: автор — владелец токена, картинка (если есть) — в хранилище.
    @Override
    public PostDto createPost(PostDto postDto, MultipartFile file) {
        Post createdPost = postMapper.toEntity(postDto);
        // Автором поста может быть только владелец токена, а не отправитель DTO:
        // имя аутентифицированного пользователя берём из контекста security.
        User author = currentUser();
        createdPost.setImageName(resolveImageName(file));
        createdPost.setUser(author);
        postRepository.save(createdPost);
        return publishPostEvent(author, createdPost);
    }

    // Чтение поста по id; результат кэшируется в Redis на 1 час.
    // Кэш живёт меньше срока presigned-ссылки (7 дней) — протухание исключено.
    @Transactional(readOnly = true)
    @Cacheable(value = "PostService::getPost", key = "#postId")
    @Override
    public PostDto getPost(Long postId) {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        PostDto postDto = postMapper.toDto(post);
        refreshImageLink(postDto);
        return postDto;
    }

    // Изменение поста (только автор): с новым файлом картинка заменяется,
    // без файла — сохраняется прежняя (правка текста не стирает изображение).
    @CachePut(value = "PostService::getPost", key = "#postId")
    @Override
    public PostDto updatePost(Long postId, PostDto postDto, MultipartFile file) {
        Post oldPost = requireOwnedPost(postId);
        Post updatedPost = postMapper.toEntity(postDto);
        String updatedImageName = resolveImageName(file);
        if (updatedImageName == null) {
            updatedImageName = oldPost.getImageName();
        }
        updatedPost.setImageName(updatedImageName);

        // Старая картинка удаляется из хранилища только при замене на новую.
        if (oldPost.getImageName() != null && !oldPost.getImageName().equals(updatedImageName)) {
            imageStorageService.deleteImage(oldPost.getImageName());
        }
        updatedPost.setId(postId);
        updatedPost.setUser(oldPost.getUser());
        postRepository.save(updatedPost);
        return publishPostEvent(oldPost.getUser(), updatedPost);
    }

    // Удаление поста (только автора) вместе с картинкой; кэш сбрасывается.
    @CacheEvict(value = "PostService::getPost", key = "#postId")
    @Override
    public Long deletePost(Long postId) {
        Post post = requireOwnedPost(postId);
        if (post.getImageName() != null) {
            imageStorageService.deleteImage(post.getImageName());
        }
        postRepository.delete(post);
        return post.getId();
    }

    // Лента активности: собственные посты + посты авторов, на которых подписан
    // текущий пользователь.
    @Transactional(readOnly = true)
    @Override
    public List<PostDto> getFeed(Pageable pageable) {
        User user = currentUser();
        Page<Post> posts = postRepository.getLastPostsFollowers(user.getId(), pageable);
        List<PostDto> result = postMapper.toListDto(posts.getContent());
        refreshImageLinks(result);
        return result;
    }

    // Все посты всех пользователей (только администратор), постранично.
    @Transactional(readOnly = true)
    @Override
    public List<PostDto> getAllPosts(Pageable pageable) {
        checkAdminAccess();
        List<PostDto> result = postMapper.toListDto(postRepository.findAll(pageable).getContent());
        refreshImageLinks(result);
        return result;
    }

    // Пост может менять/удалять только его автор: возвращает пост после проверки.
    public Post requireOwnedPost(Long postId) throws ForbiddenException, PostNotFoundException {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        if (!SecurityUtils.currentUsername().equals(post.getUser().getName())) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
        return post;
    }

    // Все посты может читать только администратор.
    public void checkAdminAccess() throws ForbiddenException {
        String username = SecurityUtils.currentUsername();
        if (userRepository.getAllNameAdmins().stream().noneMatch(x -> x.equals(username))) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }

    // Текущий (аутентифицированный) пользователь; 404, если его нет в БД.
    private User currentUser() {
        return userRepository.findByName(SecurityUtils.currentUsername()).orElseThrow(UserNotFoundException::new);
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

    // DTO поста со свежей presigned-ссылкой + событие в outbox (той же
    // транзакцией, что и пост): в ответ, в Kafka-событие (для письма) и в кэш.
    private PostDto publishPostEvent(User author, Post post) {
        PostDto postDto = postMapper.toDto(post);
        refreshImageLink(postDto);
        outboxService.append(topicNotification, author.getId(), postDto);
        return postDto;
    }

    // Свежая presigned-ссылка для одного поста: имя объекта в RustFS —
    // единственный источник правды, ссылка протухает и не хранится в БД.
    private void refreshImageLink(PostDto postDto) {
        if (postDto.getImageName() != null) {
            postDto.setImageLink(imageStorageService.getPresignedUrl(postDto.getImageName()));
        }
    }

    // То же для списка постов (лента, все посты).
    private void refreshImageLinks(List<PostDto> posts) {
        posts.forEach(this::refreshImageLink);
    }

    // Компенсация «сироты» в хранилище: картинка загружается ДО коммита
    // транзакции, и откат оставил бы её в RustFS навсегда. afterCompletion
    // вызывается в любом финале транзакции — удаляем файл только при откате.
    // Вне транзакции (юнит-тесты) файл остаётся как при старом поведении.
    private void registerImageCleanupOnRollback(String fileName) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    imageStorageService.deleteImage(fileName);
                }
            }
        });
    }
}
