package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.config.AppConfig;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.PostNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import io.minio.MinioClient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.MapperFeature;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PostController.class)
@ExtendWith(MockitoExtension.class)
@Import(AppConfig.class)
class PostControllerTest {
    private MockMvc mvc;
    @MockBean
    private PostService postService;
    // Слайс @WebMvcTest не создаёт настоящий JwtTokenProvider (нет его зависимостей),
    // поэтому мокаем — фильтр получит его и не будет ломать контекст.
    @MockBean
    private JwtTokenProvider jwtTokenProvider;
    @MockBean
    private MinioClient rustfsClient;
    @Autowired
    private WebApplicationContext context;

    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .alwaysDo(print())
                .build();
    }

    @Test
    @WithMockUser(roles = "USER")
    // Создание поста с картинкой (multipart).
    void createPost() throws Exception {
        PostRequest postRequest = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        // Multipart-запрос состоит из двух частей: "postDto" — JSON тела поста
        // (@RequestPart("postDto")), "file" — картинка (@RequestPart("file")).
        // Имя части — первый аргумент MockMultipartFile, исходное имя файла —
        // второй, поэтому картинка уходит частью "file" с именем
        // picture_for_test.jpg.
        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(postRequest).getBytes(StandardCharsets.UTF_8));

        PostResponse savedPostResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.createPost(any(), any())).thenReturn(savedPostResponse);

        mvc.perform(MockMvcRequestBuilders
                        .multipart("/api/v1/posts")
                        .file(file)
                        .file(postDtoFile))
                .andExpect(status().isCreated())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.description").value("New description"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("New message"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.authorName").value("Sergey"));

        // Картинка должна реально доехать до сервиса: иначе тест проходит,
        // хотя часть "file" не биндится и сервис получает null.
        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        verify(postService).createPost(any(), fileCaptor.capture());
        Assertions.assertEquals("picture_for_test.jpg", fileCaptor.getValue().getOriginalFilename());
        Assertions.assertTrue(fileCaptor.getValue().getBytes().length > 0);
    }

    @Test
    @WithMockUser(roles = "USER")
    // Сбой загрузки картинки -> 400.
    void createPostBadInputDataException() throws Exception {
        PostRequest postRequest = PostRequest.builder()
                .description("New description")
                .message("New message")
                .build();

        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(postRequest).getBytes(StandardCharsets.UTF_8));

        doThrow(new BadInputDataException("Некорректный файл картинки")).when(postService).createPost(any(), any());

        mvc.perform(MockMvcRequestBuilders
                        .multipart("/api/v1/posts")
                        .file(file)
                        .file(postDtoFile))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Некорректный файл картинки"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Получение поста по id.
    void getPost() throws Exception {
        PostResponse savedPostResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.getPost(savedPostResponse.getId())).thenReturn(savedPostResponse);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/" + savedPostResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.description").value("New description"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("New message"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.authorName").value("Sergey"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Несуществующий пост -> 404.
    void getPostNotFound() throws Exception {
        doThrow(new PostNotFoundException()).when(postService).getPost(1L);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/1"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: пост не найден!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Обновление поста автором.
    void updatePost() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .authorName("Sergey")
                .build();

        PostRequest requestParamPostRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(requestParamPostRequest).getBytes(StandardCharsets.UTF_8));

        PostResponse updatePostResponse = PostResponse.builder()
                .id(1L)
                .description("Update description")
                .message("Update message")
                .createdAt(LocalDateTime.parse("2024-03-19T21:33:21.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.updatePost(any(), any(), any())).thenReturn(updatePostResponse);

        MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders.multipart("/api/v1/posts/" + postResponse.getId());
        builder.with(request -> {
            request.setMethod("PUT");
            return request;
        });

        mvc.perform(builder
                        .file(file)
                        .file(postDtoFile))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.description").value("Update description"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Update message"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 21:33"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.authorName").value("Sergey"));

        // Картинка приходит в сервис как часть "file" (см. createPost).
        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        verify(postService).updatePost(any(), any(), fileCaptor.capture());
        Assertions.assertEquals("picture_for_test.jpg", fileCaptor.getValue().getOriginalFilename());
        Assertions.assertTrue(fileCaptor.getValue().getBytes().length > 0);
    }

    @Test
    @WithMockUser(roles = "USER")
    // Обновление с некорректными данными -> 400.
    void updatePostBadInputDataException() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .authorName("Sergey")
                .build();

        PostRequest requestParamPostRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(requestParamPostRequest).getBytes(StandardCharsets.UTF_8));

        doThrow(new BadInputDataException("Некорректный файл картинки")).when(postService).updatePost(any(), any(), any());

        MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders.multipart("/api/v1/posts/" + postResponse.getId());
        builder.with(request -> {
            request.setMethod("PUT");
            return request;
        });

        mvc.perform(builder
                        .file(file)
                        .file(postDtoFile))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Некорректный файл картинки"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Обновление чужого поста -> 403.
    void updatePostForbiddenException() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .authorName("Sergey")
                .build();

        PostRequest requestParamPostRequest = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(requestParamPostRequest).getBytes(StandardCharsets.UTF_8));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(postService).updatePost(any(), any(), any());

        MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders.multipart("/api/v1/posts/" + postResponse.getId());
        builder.with(request -> {
            request.setMethod("PUT");
            return request;
        });

        mvc.perform(builder
                        .file(file)
                        .file(postDtoFile))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Удаление поста автором.
    void deletePost() throws Exception {
        PostResponse deletedPostResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.deletePost(deletedPostResponse.getId())).thenReturn(deletedPostResponse.getId());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/posts/" + deletedPostResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string("Пост с id = 1 удалён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Удаление чужого поста -> 403.
    void deletePostAccessDenied() throws Exception {
        PostResponse deletedPostResponse = PostResponse.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(postService).deletePost(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/posts/" + deletedPostResponse.getId()))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Лента активности с пагинацией.
    void getFeed() throws Exception {
        PostResponse postResponse1 = PostResponse.builder()
                .id(1L)
                .description("Description 1")
                .message("Message 1")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test1.jpg")
                .authorName("Sergey")
                .build();

        PostResponse postResponse2 = PostResponse.builder()
                .id(2L)
                .description("Description 2")
                .message("Message 2")
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test2.jpg")
                .authorName("Ilya")
                .build();

        when(postService.getFeed(any())).thenReturn(List.of(postResponse1, postResponse2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/feed")
                        .param("page", String.valueOf(0))
                        .param("size", String.valueOf(2))
                        .param("isSortAsDesc", String.valueOf(true)))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].description").value("Description 1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].message").value("Message 1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test1.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].authorName").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].description").value("Description 2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].message").value("Message 2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].createdAt").value("2024-03-20 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test2.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].authorName").value("Ilya"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Лента без подписок -> пустой список.
    void getFeedWhenUserNotFound() throws Exception {
        doThrow(new UserNotFoundException()).when(postService).getFeed(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/feed")
                        .param("page", String.valueOf(0))
                        .param("size", String.valueOf(2))
                        .param("isSortAsDesc", String.valueOf(true)))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: пользователь не найден!"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    // Все посты (только ADMIN).
    void getAllPosts() throws Exception {
        PostResponse postResponse1 = PostResponse.builder()
                .id(1L)
                .description("Description 1")
                .message("Message 1")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test1.jpg")
                .authorName("Sergey")
                .build();

        PostResponse postResponse2 = PostResponse.builder()
                .id(2L)
                .description("Description 2")
                .message("Message 2")
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test2.jpg")
                .authorName("Ilya")
                .build();

        when(postService.getAllPosts(any())).thenReturn(List.of(postResponse1, postResponse2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].description").value("Description 1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].message").value("Message 1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test1.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].authorName").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].description").value("Description 2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].message").value("Message 2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].createdAt").value("2024-03-20 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test2.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].authorName").value("Ilya"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Все посты не-админом -> 403.
    void getAllPostsNotAdmin() throws Exception {
        PostResponse postResponse1 = PostResponse.builder()
                .id(1L)
                .description("Description 1")
                .message("Message 1")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test1.jpg")
                .authorName("Sergey")
                .build();

        PostResponse postResponse2 = PostResponse.builder()
                .id(2L)
                .description("Description 2")
                .message("Message 2")
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test2.jpg")
                .authorName("Ilya")
                .build();

        when(postService.getAllPosts(any())).thenReturn(List.of(postResponse1, postResponse2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    // Отрицательный номер страницы -> 400 (HandlerMethodValidationException:
    // ограничения @Min/@Max на параметрах метода контроллера).
    void getAllPostsInvalidPage() throws Exception {
        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts")
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").exists());

        // Сервис не дёргается: валидация отсекает запрос до вызова.
        verify(postService, never()).getAllPosts(any());
    }

    public static String asJsonString(final Object obj) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.disable(MapperFeature.USE_ANNOTATIONS);
            return mapper.writeValueAsString(obj);

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
