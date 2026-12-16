package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.StorageException;
import com.utochkin.kafkaproducerforsma.mappers.PostMapper;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.PostRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.outbox.OutboxService;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.services.impl.PostServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;

/**
 * Юнит-тесты сервиса постов. Хранилище картинок подменяется моком
 * ImageStorageService, поэтому ни один тест не ходит в RustFS.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostServiceImplTest {
    @InjectMocks
    private PostServiceImpl postService;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostRepository postRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ImageStorageService imageStorageService;
    @Mock
    private OutboxService outboxService;
    @Mock
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private MultipartFile multipartFile;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;
    @Mock
    private PageRequest pageRequest;
    PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private static final String IMAGE_NAME = "UUID + Date + picture_for_test.jpg";
    private static final String IMAGE_URL = "http://localhost:9000/images/UUID_Date_picture_for_test.jpg";

    // SecurityContextHolder — thread-local: контекст, оставленный после
    // теста, «протекает» в тесты, идущие позже в том же потоке. Чистим.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Создание поста с картинкой: хранилище возвращает имя и presigned-ссылку.
    @Test
    void createPostWithMultipartFile() {
        PostRequest request = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        Post post = Post.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.now())
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        when(postMapper.toEntity(request)).thenReturn(post);

        when(currentUserProvider.currentUser()).thenReturn(user);

        // Хранилище возвращает уникальное имя и presigned-ссылку.
        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        post.setImageName(IMAGE_NAME);
        post.setUser(user);

        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("New description")
                .message("New message")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("New description")
                .message("New message")
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toEvent(post)).thenReturn(event);
        when(postMapper.toResponse(post)).thenReturn(response);

        Assertions.assertEquals(response, postService.createPost(request, multipartFile));
        verify(postRepository, times(1)).save(post);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(event));
    }

    // Создание поста без картинки: хранилище не вызывается вовсе.
    @Test
    void createPostWithOutMultipartFile() {
        PostRequest request = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        Post post = Post.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.now())
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        when(postMapper.toEntity(request)).thenReturn(post);

        when(currentUserProvider.currentUser()).thenReturn(user);

        post.setImageName(null);
        post.setUser(user);

        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("New description")
                .message("New message")
                .imageName(null)
                .imageLink(null)
                .build();

        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("New description")
                .message("New message")
                .imageLink(null)
                .build();

        when(postMapper.toEvent(post)).thenReturn(event);
        when(postMapper.toResponse(post)).thenReturn(response);

        Assertions.assertEquals(response, postService.createPost(request, null));
        verify(postRepository, times(1)).save(post);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(event));
        // Без файла хранилище не должно вызываться вовсе.
        verify(imageStorageService, never()).uploadImage(any());
    }

    // Сбой загрузки картинки: пост не сохраняется и в Kafka ничего не уходит.
    @Test
    void createPostWhenImageUploadFails() {
        PostRequest request = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        Post post = Post.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.now())
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        when(postMapper.toEntity(request)).thenReturn(post);

        when(currentUserProvider.currentUser()).thenReturn(user);

        when(imageStorageService.uploadImage(multipartFile))
                .thenThrow(new BadInputDataException("Image upload failed"));

        // Сбой загрузки картинки: пост не сохраняется и в Kafka ничего не уходит.
        Assertions.assertThrows(BadInputDataException.class, () -> postService.createPost(request, multipartFile));
        verify(postRepository, never()).save(any());
        verify(outboxService, never()).append(any(), anyLong(), any());
    }

    // Откат транзакции после загрузки картинки: компенсация удаляет файл
    // из хранилища в afterCompletion(ROLLED_BACK); при коммите файл живёт.
    // Синхронизацию регистрируем вручную (initSynchronization) — юнит-тест
    // без транзакции, afterCompletion вызываем сам, как это сделал бы Spring.
    @Test
    void createPostRollbackCleansUpUploadedImage() {
        PostRequest request = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        Post post = Post.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.now())
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        when(postMapper.toEntity(request)).thenReturn(post);
        when(currentUserProvider.currentUser()).thenReturn(user);
        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);
        when(postMapper.toEvent(any(Post.class))).thenReturn(PostCreatedEvent.builder().build());
        when(postMapper.toResponse(any(Post.class))).thenReturn(PostResponse.builder().build());

        TransactionSynchronizationManager.initSynchronization();
        try {
            postService.createPost(request, multipartFile);
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            Assertions.assertEquals(1, synchronizations.size());

            // Коммит: загруженная картинка остаётся в хранилище.
            synchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            verify(imageStorageService, never()).deleteImage(any());

            // Откат: «сирота» удаляется компенсацией.
            synchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            verify(imageStorageService, times(1)).deleteImage(IMAGE_NAME);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // Сбой компенсации при откате не вылетает из afterCompletion наружу:
    // Spring такие исключения глотает, наш try/catch логирует с именем файла.
    @Test
    void createPostRollbackCleanupFailureIsSwallowedAndLogged() {
        PostRequest request = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        Post post = Post.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.now())
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        when(postMapper.toEntity(request)).thenReturn(post);
        when(currentUserProvider.currentUser()).thenReturn(user);
        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);
        when(postMapper.toEvent(any(Post.class))).thenReturn(PostCreatedEvent.builder().build());
        when(postMapper.toResponse(any(Post.class))).thenReturn(PostResponse.builder().build());
        doThrow(new StorageException("Не удалось удалить картинку из хранилища", new java.io.IOException("connection reset")))
                .when(imageStorageService).deleteImage(IMAGE_NAME);

        TransactionSynchronizationManager.initSynchronization();
        try {
            postService.createPost(request, multipartFile);
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();

            // Без try/catch в компенсации StorageException вылетел бы отсюда
            // наружу и упал бы тест.
            Assertions.assertDoesNotThrow(() ->
                    synchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(imageStorageService, times(1)).deleteImage(IMAGE_NAME);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // Чтение поста по id.
    @Test
    void getPost() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(IMAGE_NAME)
                .user(user)
                .build();


        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description(post.getDescription())
                .message(post.getMessage())
                .imageLink(IMAGE_URL)
                .authorName(post.getUser().getName())
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        // Ссылка протухает и в БД не хранится: getPost выдаёт свежую по imageName.
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        when(postMapper.toResponse(post)).thenReturn(response);

        Assertions.assertEquals(response, postService.getPost(post.getId()));
    }

    // Чтение несуществующего поста -> 404.
    @Test
    void getNotExistPost() {
        doThrow(PostNotFoundException.class).when(postRepository).findById(anyLong());
        Assertions.assertThrows(PostNotFoundException.class, () -> postService.getPost(anyLong()));
    }

    // Автор меняет пост: новая картинка загружается, старая удаляется.
    // created_at и id не меняются — правка не «прыгает» в начало ленты.
    @Test
    void updatePost() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        // В старом посте была картинка с другим именем.
        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user)
                .build();
        LocalDateTime createdAtBefore = post.getCreatedAt();

        PostRequest updateRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toEvent(post)).thenReturn(event);
        when(postMapper.toResponse(post)).thenReturn(response);

        Assertions.assertEquals(response, postService.updatePost(post.getId(), updateRequest, multipartFile));

        // Текст переносится маппером в существующую сущность, явного save нет:
        // правку закоммитит dirty checking.
        verify(postMapper, times(1)).update(post, updateRequest);
        verify(postRepository, never()).save(any(Post.class));
        // Новое имя картинки выставлено сущности, служебные поля не тронуты.
        Assertions.assertEquals(IMAGE_NAME, post.getImageName());
        Assertions.assertEquals(1L, post.getId());
        Assertions.assertEquals(user, post.getUser());
        Assertions.assertEquals(createdAtBefore, post.getCreatedAt());
        // Старая картинка удалена из хранилища (вне транзакции — сразу).
        verify(imageStorageService, times(1)).deleteImage("UUID + Date + picture.jpg");
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(event));
    }

    // Чужой пост менять нельзя -> ForbiddenException.
    @Test
    void updatePostAccessDenied() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user2)
                .build();


        PostRequest updateRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        Assertions.assertNotEquals(user.getId(), post.getUser().getId());

        // Чужой пост менять нельзя.
        Assertions.assertThrows(ForbiddenException.class, () -> postService.updatePost(post.getId(), updateRequest, multipartFile));
        verify(postMapper, never()).update(any(Post.class), any(PostRequest.class));
        verify(imageStorageService, never()).deleteImage(any());
    }

    // Пост изначально без картинки: при обновлении удалять из хранилища нечего.
    @Test
    void updatePostWhenInitiallyWasNoImage() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(null)
                .user(user)
                .build();


        PostRequest updateRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toEvent(post)).thenReturn(event);
        when(postMapper.toResponse(post)).thenReturn(response);

        Assertions.assertEquals(response, postService.updatePost(post.getId(), updateRequest, multipartFile));
        // Раньше картинки не было — удалять из хранилища нечего.
        verify(imageStorageService, never()).deleteImage(any());
        // Новая картинка назначена посту.
        Assertions.assertEquals(IMAGE_NAME, post.getImageName());
        verify(postRepository, never()).save(any(Post.class));
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(event));
    }

    // Апдейт без файла: прежняя картинка сохраняется (правка текста не
    // стирает изображение), в хранилище ничего не загружается и не удаляется.
    @Test
    void updatePostWithoutFileKeepsOldImage() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user)
                .build();


        PostRequest updateRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        when(imageStorageService.getPresignedUrl("UUID + Date + picture.jpg")).thenReturn(IMAGE_URL);

        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageName("UUID + Date + picture.jpg")
                .imageLink(IMAGE_URL)
                .build();

        PostResponse expectedResponse = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description("Update description")
                .message("Update message")
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toEvent(post)).thenReturn(event);
        when(postMapper.toResponse(post)).thenReturn(expectedResponse);

        Assertions.assertEquals(expectedResponse, postService.updatePost(post.getId(), updateRequest, null));
        verify(imageStorageService, never()).uploadImage(any());
        verify(imageStorageService, never()).deleteImage(any());
        // Файла нет: imageName остаётся прежним.
        Assertions.assertEquals("UUID + Date + picture.jpg", post.getImageName());
        verify(postRepository, never()).save(any(Post.class));
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(event));
    }

    // Удаление поста с картинкой: картинка удаляется вместе с постом.
    @Test
    void deletePostWithImage() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user)
                .build();


        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        Assertions.assertEquals(post.getId(), postService.deletePost(post.getId()));
        // Картинка удаляется вместе с постом (вне транзакции — сразу).
        verify(imageStorageService, times(1)).deleteImage("UUID + Date + picture.jpg");
        verify(postRepository, times(1)).delete(post);
    }

    // Удаление поста без картинки: хранилище не вызывается.
    @Test
    void deletePostWithoutImage() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(null)
                .user(user)
                .build();


        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(currentUserProvider.currentUser()).thenReturn(user);

        Assertions.assertEquals(post.getId(), postService.deletePost(post.getId()));
        verify(imageStorageService, never()).deleteImage(any());
        verify(postRepository, times(1)).delete(post);
    }

    // Лента: посты обоих подписок, порядок ASC по времени создания.
    @Test
    void getFeed() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .followers(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .followers(new HashSet<>())
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .followers(new HashSet<>())
                .build();

        Post post1 = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("Description 1")
                .message("Message 1")
                .imageName("UUID + Date + picture1.jpg")
                .user(user2)
                .build();

        Post post2 = Post.builder()
                .id(2L)
                .createdAt(LocalDateTime.now().plusSeconds(30))
                .description("Description 1")
                .message("Message 2")
                .imageName("UUID + Date + picture2.jpg")
                .user(user3)
                .build();

        user1.addFollower(user2);
        user1.addFollower(user3);

        PostResponse postResponse1 = PostResponse.builder()
                .id(1L)
                .createdAt(post1.getCreatedAt())
                .description(post1.getDescription())
                .message(post1.getMessage())
                .imageLink("http://localhost:9000/images/UUID_Date_picture1.jpg")
                .authorName(post1.getUser().getName())
                .build();

        PostResponse postResponse2 = PostResponse.builder()
                .id(2L)
                .createdAt(post2.getCreatedAt())
                .description(post2.getDescription())
                .message(post2.getMessage())
                .imageLink("http://localhost:9000/images/UUID_Date_picture2.jpg")
                .authorName(post2.getUser().getName())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);

        when(pageRequest.getPageNumber()).thenReturn(0);
        when(pageRequest.getPageSize()).thenReturn(2);
        when(pageRequest.getSort()).thenReturn(Sort.by("created_at"));

        Page<Post> lastPostsFollowers = new PageImpl<>(List.of(post1, post2));

        // Свежие presigned-ссылки генерируются при выдаче ленты.
        when(imageStorageService.getPresignedUrl("UUID + Date + picture1.jpg"))
                .thenReturn("http://localhost:9000/images/UUID_Date_picture1.jpg");
        when(imageStorageService.getPresignedUrl("UUID + Date + picture2.jpg"))
                .thenReturn("http://localhost:9000/images/UUID_Date_picture2.jpg");

        when(postRepository.getLastPostsFollowers(user1.getId(), pageRequest)).thenReturn(lastPostsFollowers);

        when(postMapper.toResponse(post1)).thenReturn(postResponse1);
        when(postMapper.toResponse(post2)).thenReturn(postResponse2);

        Assertions.assertEquals(List.of(postResponse1, postResponse2), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postResponse2, postResponse1), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postResponse1), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postResponse2), postService.getFeed(pageRequest));
    }

    // Нет подписок — лента пустая (старое имя сценария: только посты подписок).
    @Test
    void getFeedWhenNoSubscriptions() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .followers(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);

        when(pageRequest.getPageNumber()).thenReturn(0);
        when(pageRequest.getPageSize()).thenReturn(2);
        when(pageRequest.getSort()).thenReturn(Sort.by("created_at"));

        Page<Post> lastPostsFollowers = new PageImpl<>(Collections.emptyList());

        when(postRepository.getLastPostsFollowers(user1.getId(), pageRequest)).thenReturn(lastPostsFollowers);

        Assertions.assertEquals(Collections.emptyList(), postService.getFeed(pageRequest));
    }

    // Администратор читает все посты.
    @Test
    void getAllPosts() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user1)
                .build();


        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        PostResponse response = PostResponse.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description(post.getDescription())
                .message(post.getMessage())
                .imageLink("http://localhost:9000/images/UUID_Date_picture.jpg")
                .build();

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(postRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(post)));
        when(postMapper.toResponse(post)).thenReturn(response);
        // Свежая presigned-ссылка генерируется при выдаче (колонки в БД нет).
        when(imageStorageService.getPresignedUrl("UUID + Date + picture.jpg"))
                .thenReturn("http://localhost:9000/images/UUID_Date_picture.jpg");

        Assertions.assertEquals(List.of(response), postService.getAllPosts(PageRequest.of(0, 10)));
    }

    // Не-администратор не может читать все посты -> ForbiddenException.
    @Test
    void getAllPostsAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        // Проверка прав отклоняет не-администратора.
        doThrow(ForbiddenException.class).when(adminAccessChecker).checkAdminAccess();

        // Не-администратор не может читать все посты.
        Assertions.assertThrows(ForbiddenException.class, () -> postService.getAllPosts(PageRequest.of(0, 10)));
    }

}
