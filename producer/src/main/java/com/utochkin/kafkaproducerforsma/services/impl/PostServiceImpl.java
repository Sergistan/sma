package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.PostMapper;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.outbox.OutboxService;
import com.utochkin.kafkaproducerforsma.repository.PostRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Сервис постов: CRUD, лента подписок, картинки в объектном хранилище
 * (через ImageStorageService). События о постах пишутся в outbox в той же
 * транзакции — их доставкой в Kafka занимается KafkaOutboxRelay.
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
        // Имя аутентифицированного пользователя берём из контекста security,
        // а не из DTO: автором поста может быть только владелец токена.
        String name = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepository.findByName(name).orElseThrow(UserNotFoundException::new);

        if (file == null) {
            createdPost.setImageName(null);
            createdPost.setImageLink(null);
        } else {
            String fileName = imageStorageService.uploadImage(file);
            createdPost.setImageName(fileName);
            createdPost.setImageLink(imageStorageService.getPresignedUrl(fileName));
        }

        createdPost.setUser(user);
        postRepository.save(createdPost);
        PostDto savedPostDto = postMapper.toDto(createdPost);

        // Событие пишется в outbox той же транзакцией, что и пост: атомарно.
        outboxService.append(topicNotification, user.getId(), savedPostDto);

        return savedPostDto;
    }

    // Чтение поста по id; результат кэшируется в Redis на 1 час.
    @Transactional(readOnly = true)
    @Cacheable(value = "PostService::getPost", key = "#postId")
    @Override
    public PostDto getPost(Long postId) {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        return postMapper.toDto(post);
    }

    // Изменение поста (только автор): новая картинка загружается, старая удаляется.
    @CachePut(value = "PostService::getPost", key = "#postId")
    @Override
    public PostDto updatePost(Long postId, PostDto postDto, MultipartFile file) {
        Post post = checkAccessReturnPostId(postId);
        Post updatePost = postMapper.toEntity(postDto);

        if (file == null) {
            updatePost.setImageName(null);
            updatePost.setImageLink(null);
        } else {
            String fileName = imageStorageService.uploadImage(file);
            updatePost.setImageLink(imageStorageService.getPresignedUrl(fileName));
            updatePost.setImageName(fileName);
        }

        // Старая картинка удаляется только после успешной загрузки новой.
        if (post.getImageName() != null) {
            imageStorageService.deleteImage(post.getImageName());
        }
        updatePost.setId(postId);
        updatePost.setUser(post.getUser());
        postRepository.save(updatePost);
        PostDto updatedPostDto = postMapper.toDto(updatePost);

        outboxService.append(topicNotification, post.getUser().getId(), updatedPostDto);

        return updatedPostDto;
    }

    // Удаление поста (только автора) вместе с картинкой; кэш сбрасывается.
    @CacheEvict(value = "PostService::getPost", key = "#postId")
    @Override
    public Long deletePost(Long postId) {
        Post post = checkAccessReturnPostId(postId);
        if (post.getImageName() != null) {
            imageStorageService.deleteImage(post.getImageName());
        }
        postRepository.delete(post);
        return post.getId();
    }

    // Лента активности: посты авторов, на которых подписан текущий пользователь.
    @Transactional(readOnly = true)
    @Override
    public List<PostDto> getFeedUser(Pageable pageable) {
        String name = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepository.findByName(name).orElseThrow(UserNotFoundException::new);
        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user.getId(), pageable);
        List<Post> content = lastPostsFollowers.getContent();
        return postMapper.toListDto(content);
    }

    // Все посты всех пользователей (только администратор).
    @Transactional(readOnly = true)
    @Override
    public List<PostDto> getAllPosts() {
        checkAccessByAdmin();
        return postMapper.toListDto(postRepository.findAll());
    }

    // Пост может менять только его автор.
    public Post checkAccessReturnPostId(Long postId) throws ForbiddenException, PostNotFoundException {
        Post post = postRepository.findById(postId).orElseThrow(PostNotFoundException::new);
        String name = SecurityContextHolder.getContext().getAuthentication().getName();
        if (!name.equals(post.getUser().getName())) {
            throw new ForbiddenException("Error: access denied!");
        } else return post;
    }

    // Все посты может читать только администратор.
    public void checkAccessByAdmin() throws ForbiddenException {
        String name = SecurityContextHolder.getContext().getAuthentication().getName();
        List<String> allNameAdmins = userRepository.getAllNameAdmins();
        if (allNameAdmins.stream().noneMatch(x -> x.equals(name))) {
            throw new ForbiddenException("Error: access denied!");
        }
    }
}
