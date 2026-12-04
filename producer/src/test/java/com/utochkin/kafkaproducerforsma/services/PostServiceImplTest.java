package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.PostMapper;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.PostRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.outbox.OutboxService;
import com.utochkin.kafkaproducerforsma.services.impl.PostServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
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

    // Создание поста с картинкой: хранилище возвращает имя и presigned-ссылку.
    @Test
    void createPostWithMultipartFile() {
        PostDto postDto = PostDto.builder()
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

        when(postMapper.toEntity(postDto)).thenReturn(post);

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user.getName())).thenReturn(Optional.of(user));

        // Хранилище возвращает уникальное имя и presigned-ссылку.
        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        post.setImageName(IMAGE_NAME);
        post.setUser(user);

        PostDto postDtoWithPicture = PostDto.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toDto(post)).thenReturn(postDtoWithPicture);

        Assertions.assertEquals(postDtoWithPicture, postService.createPost(postDto, multipartFile));
        verify(postRepository, times(1)).save(post);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(postDtoWithPicture));
    }

    // Создание поста без картинки: хранилище не вызывается вовсе.
    @Test
    void createPostWithOutMultipartFile() {
        PostDto postDto = PostDto.builder()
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

        when(postMapper.toEntity(postDto)).thenReturn(post);

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user.getName())).thenReturn(Optional.of(user));

        post.setImageName(null);
        post.setUser(user);

        PostDto postDtoWithPicture = PostDto.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(null)
                .imageLink(null)
                .build();

        when(postMapper.toDto(post)).thenReturn(postDtoWithPicture);

        Assertions.assertEquals(postDtoWithPicture, postService.createPost(postDto, null));
        verify(postRepository, times(1)).save(post);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(postDtoWithPicture));
        // Без файла хранилище не должно вызываться вовсе.
        verify(imageStorageService, never()).uploadImage(any());
    }

    // Сбой загрузки картинки: пост не сохраняется и в Kafka ничего не уходит.
    @Test
    void createPostWhenImageUploadFails() {
        PostDto postDto = PostDto.builder()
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

        when(postMapper.toEntity(postDto)).thenReturn(post);

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user.getName())).thenReturn(Optional.of(user));

        when(imageStorageService.uploadImage(multipartFile))
                .thenThrow(new BadInputDataException("Image upload failed"));

        // Сбой загрузки картинки: пост не сохраняется и в Kafka ничего не уходит.
        Assertions.assertThrows(BadInputDataException.class, () -> postService.createPost(postDto, multipartFile));
        verify(postRepository, never()).save(any());
        verify(outboxService, never()).append(any(), anyLong(), any());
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(IMAGE_NAME)
                .user(user)
                .build();

        user.setPosts(List.of(post));

        PostDto postDto = PostDto.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description(post.getDescription())
                .message(post.getMessage())
                .imageName(post.getImageName())
                .imageLink(IMAGE_URL)
                .authorName(post.getUser().getName())
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        // Ссылка протухает и в БД не хранится: getPost выдаёт свежую по imageName.
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        when(postMapper.toDto(post)).thenReturn(postDto);

        Assertions.assertEquals(postDto, postService.getPost(post.getId()));
    }

    // Чтение несуществующего поста -> 404.
    @Test
    void getNotExistPost() {
        doThrow(PostNotFoundException.class).when(postRepository).findById(anyLong());
        Assertions.assertThrows(PostNotFoundException.class, () -> postService.getPost(anyLong()));
    }

    // Автор меняет пост: новая картинка загружается, старая удаляется.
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
                .posts(new ArrayList<>())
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

        user.setPosts(List.of(post));

        PostDto updatePostDto = PostDto.builder()
                .description("Update description")
                .message("Update message")
                .build();

        Post updatePost = Post.builder()
                .description("Update description")
                .message("Update message")
                .createdAt(LocalDateTime.now())
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertTrue(post.getUser().getName().equals(user.getName()));

        when(postMapper.toEntity(updatePostDto)).thenReturn(updatePost);

        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        updatePost.setImageName(IMAGE_NAME);

        updatePost.setId(post.getId());
        updatePost.setUser(post.getUser());

        PostDto updatePostDtoWithPicture = PostDto.builder()
                .id(1L)
                .createdAt(updatePost.getCreatedAt())
                .description(updatePost.getDescription())
                .message(updatePost.getMessage())
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toDto(updatePost)).thenReturn(updatePostDtoWithPicture);

        Assertions.assertEquals(updatePostDtoWithPicture, postService.updatePost(post.getId(), updatePostDto, multipartFile));
        // Старая картинка должна быть удалена из хранилища.
        verify(imageStorageService, times(1)).deleteImage("UUID + Date + picture.jpg");
        verify(postRepository, times(1)).save(updatePost);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(updatePostDtoWithPicture));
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user2)
                .build();

        user2.setPosts(List.of(post));

        PostDto updatePostDto = PostDto.builder()
                .description("Update description")
                .message("Update message")
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertFalse(user.getName().equals(post.getUser().getName()));

        // Чужой пост менять нельзя.
        Assertions.assertThrows(ForbiddenException.class, () -> postService.updatePost(post.getId(), updatePostDto, multipartFile));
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(null)
                .user(user)
                .build();

        user.setPosts(List.of(post));

        PostDto updatePostDto = PostDto.builder()
                .description("Update description")
                .message("Update message")
                .build();

        Post updatePost = Post.builder()
                .description("Update description")
                .message("Update message")
                .createdAt(LocalDateTime.now())
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertTrue(post.getUser().getName().equals(user.getName()));

        when(postMapper.toEntity(updatePostDto)).thenReturn(updatePost);

        when(imageStorageService.uploadImage(multipartFile)).thenReturn(IMAGE_NAME);
        when(imageStorageService.getPresignedUrl(IMAGE_NAME)).thenReturn(IMAGE_URL);

        updatePost.setImageName(IMAGE_NAME);

        updatePost.setId(post.getId());
        updatePost.setUser(post.getUser());

        PostDto updatePostDtoWithPicture = PostDto.builder()
                .id(1L)
                .createdAt(updatePost.getCreatedAt())
                .description(updatePost.getDescription())
                .message(updatePost.getMessage())
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toDto(updatePost)).thenReturn(updatePostDtoWithPicture);

        Assertions.assertEquals(updatePostDtoWithPicture, postService.updatePost(post.getId(), updatePostDto, multipartFile));
        // Раньше картинки не было — удалять из хранилища нечего.
        verify(imageStorageService, never()).deleteImage(any());
        verify(postRepository, times(1)).save(updatePost);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(updatePostDtoWithPicture));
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user)
                .build();

        user.setPosts(List.of(post));

        PostDto updatePostDto = PostDto.builder()
                .description("Update description")
                .message("Update message")
                .build();

        Post updatePost = Post.builder()
                .description("Update description")
                .message("Update message")
                .createdAt(LocalDateTime.now())
                .build();

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(postMapper.toEntity(updatePostDto)).thenReturn(updatePost);
        when(imageStorageService.getPresignedUrl("UUID + Date + picture.jpg")).thenReturn(IMAGE_URL);

        // Файла нет: imageName остаётся прежним.
        updatePost.setImageName("UUID + Date + picture.jpg");
        updatePost.setId(post.getId());
        updatePost.setUser(post.getUser());

        PostDto expectedDto = PostDto.builder()
                .id(1L)
                .createdAt(updatePost.getCreatedAt())
                .description(updatePost.getDescription())
                .message(updatePost.getMessage())
                .imageName("UUID + Date + picture.jpg")
                .imageLink(IMAGE_URL)
                .build();

        when(postMapper.toDto(updatePost)).thenReturn(expectedDto);

        Assertions.assertEquals(expectedDto, postService.updatePost(post.getId(), updatePostDto, null));
        verify(imageStorageService, never()).uploadImage(any());
        verify(imageStorageService, never()).deleteImage(any());
        verify(postRepository, times(1)).save(updatePost);
        verify(outboxService, times(1)).append(any(), eq(user.getId()), eq(expectedDto));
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName("UUID + Date + picture.jpg")
                .user(user)
                .build();

        user.setPosts(List.of(post));

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertTrue(post.getUser().getName().equals(user.getName()));

        Assertions.assertEquals(post.getId(), postService.deletePost(post.getId()));
        // Картинка удаляется вместе с постом.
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
                .posts(new ArrayList<>())
                .build();

        Post post = Post.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .description("New description")
                .message("New message")
                .imageName(null)
                .user(user)
                .build();

        user.setPosts(List.of(post));

        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertTrue(post.getUser().getName().equals(user.getName()));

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
                .posts(new ArrayList<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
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

        user2.setPosts(List.of(post1));
        user3.setPosts(List.of(post2));
        user1.addFollower(user2);
        user1.addFollower(user3);

        PostDto postDto1 = PostDto.builder()
                .id(1L)
                .createdAt(post1.getCreatedAt())
                .description(post1.getDescription())
                .message(post1.getMessage())
                .imageName(post1.getImageName())
                .imageLink("http://localhost:9000/images/UUID_Date_picture1.jpg")
                .authorName(post1.getUser().getName())
                .build();

        PostDto postDto2 = PostDto.builder()
                .id(2L)
                .createdAt(post2.getCreatedAt())
                .description(post2.getDescription())
                .message(post2.getMessage())
                .imageName(post2.getImageName())
                .imageLink("http://localhost:9000/images/UUID_Date_picture2.jpg")
                .authorName(post2.getUser().getName())
                .build();

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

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

        List<Post> content = lastPostsFollowers.getContent();

        when(postMapper.toListDto(content)).thenReturn(List.of(postDto1, postDto2));

        Assertions.assertEquals(List.of(postDto1, postDto2), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postDto2, postDto1), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postDto1), postService.getFeed(pageRequest));
        Assertions.assertNotEquals(List.of(postDto2), postService.getFeed(pageRequest));
    }

    // Нет подписок — лента пустая (старое имя сценария: только посты подписок).
    @Test
    void getFeedWhenNoSubscriptions() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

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

        user1.setPosts(List.of(post));

        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        PostDto postDto = PostDto.builder()
                .id(1L)
                .createdAt(post.getCreatedAt())
                .description(post.getDescription())
                .message(post.getMessage())
                .imageName(post.getImageName())
                .imageLink("http://localhost:9000/images/UUID_Date_picture.jpg")
                .build();

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.getAllNameAdmins()).thenReturn(List.of(user2.getName()));
        when(postRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(post)));
        when(postMapper.toListDto(List.of(post))).thenReturn(List.of(postDto));
        // Свежая presigned-ссылка генерируется при выдаче (колонки в БД нет).
        when(imageStorageService.getPresignedUrl("UUID + Date + picture.jpg"))
                .thenReturn("http://localhost:9000/images/UUID_Date_picture.jpg");

        Assertions.assertEquals(List.of(postDto), postService.getAllPosts(PageRequest.of(0, 10)));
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

        when(userRepository.getAllNameAdmins()).thenReturn(List.of(user2.getName()));

        // Не-администратор не может читать все посты.
        Assertions.assertThrows(ForbiddenException.class, () -> postService.getAllPosts(PageRequest.of(0, 10)));
    }

}
