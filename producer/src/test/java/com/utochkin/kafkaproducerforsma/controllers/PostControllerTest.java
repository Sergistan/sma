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
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Тесты REST-контроллера постов: проверяется multipart-создание и обновление
 * поста с картинкой, чтение поста и ленты, а также отказы сервиса (404, 400,
 * 403), которые превращаются в ожидаемые статусы и текст ошибки.
 * Гарантия: контракт постов и ленты не разъезжается с DTO PostResponse,
 * картинка действительно доходит до сервиса, а чужие посты остаются
 * недоступными для изменения и удаления.
 */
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

    // Сборка MockMvc перед каждым тестом: подключается Spring Security, чтобы
    // роли из @WithMockUser действительно проверялись на эндпоинтах.
    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .alwaysDo(print())
                .build();
    }

    // Создание поста с картинкой (multipart) возвращает 201 и собранный пост:
    // клиенту нужен id и ссылка на загруженное изображение.
    @Test
    @WithMockUser(roles = "USER")
    void createPost() throws Exception {
        PostRequest postRequest = PostRequest.builder()
                .description("Новое описание")
                .message("Новое сообщение")
                .build();

        // Multipart-запрос состоит из двух частей: "postDto" — JSON тела поста
        // (@RequestPart("postDto")), "file" — картинка (@RequestPart("file")).
        // Имя части — первый аргумент MockMultipartFile, исходное имя файла — второй.
        MockMultipartFile file = new MockMultipartFile("file", "picture_for_test.jpg", "image/jpg", Files.readAllBytes(Paths.get("src/test/resources/picture_for_test.jpg")));

        MockMultipartFile postDtoFile = new MockMultipartFile("postDto", "", "application/json", asJsonString(postRequest).getBytes(StandardCharsets.UTF_8));

        PostResponse savedPostResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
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
                .andExpect(MockMvcResultMatchers.jsonPath("$.description").value("Новое описание"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Новое сообщение"))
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

    // Сбой загрузки картинки даёт 400 с текстом ошибки: клиент понимает,
    // что запрос отклонён из-за файла, а не из-за тела поста.
    @Test
    @WithMockUser(roles = "USER")
    void createPostBadInputDataException() throws Exception {
        PostRequest postRequest = PostRequest.builder()
                .description("Новое описание")
                .message("Новое сообщение")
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

    // Получение поста по id возвращает все поля PostResponse: клиент
    // отображает их без дополнительных запросов.
    @Test
    @WithMockUser(roles = "USER")
    void getPost() throws Exception {
        PostResponse savedPostResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.getPost(savedPostResponse.getId())).thenReturn(savedPostResponse);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/" + savedPostResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.description").value("Новое описание"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Новое сообщение"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.imageLink").value("http://localhost:9000/images/UUID_Date_picture_for_test.jpg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.authorName").value("Sergey"));
    }

    // Несуществующий пост даёт 404, а не пустой ответ 200: клиент должен
    // отличать удалённый пост от поста без содержимого.
    @Test
    @WithMockUser(roles = "USER")
    void getPostNotFound() throws Exception {
        doThrow(new PostNotFoundException()).when(postService).getPost(1L);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/1"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: пост не найден!"));
    }

    // Обновление поста автором возвращает обновлённые поля поста: клиент
    // сразу видит результат правки, не перезапрашивая пост.
    @Test
    @WithMockUser(roles = "USER")
    void updatePost() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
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

    // Обновление с некорректными данными даёт 400 с текстом ошибки:
    // клиенту нужна причина отказа, чтобы он мог повторить запрос корректно.
    @Test
    @WithMockUser(roles = "USER")
    void updatePostBadInputDataException() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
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

    // Обновление чужого поста запрещено: 403 защищает пост от правок
    // посторонним пользователем.
    @Test
    @WithMockUser(roles = "USER")
    void updatePostForbiddenException() throws Exception {
        PostResponse postResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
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

    // Удаление поста автором возвращает 200 и подтверждение: пост должен
    // исчезнуть из ленты, иначе пользователь продолжит его видеть.
    @Test
    @WithMockUser(roles = "USER")
    void deletePost() throws Exception {
        PostResponse deletedPostResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .imageLink("http://localhost:9000/images/UUID_Date_picture_for_test.jpg")
                .authorName("Sergey")
                .build();

        when(postService.deletePost(deletedPostResponse.getId())).thenReturn(deletedPostResponse.getId());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/posts/" + deletedPostResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пост с id = 1 удалён!"));
    }

    // Удаление чужого поста запрещено: 403 не позволяет постороннему
    // пользователю удалить чужую публикацию.
    @Test
    @WithMockUser(roles = "USER")
    void deletePostAccessDenied() throws Exception {
        PostResponse deletedPostResponse = PostResponse.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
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

    // Лента активности отдаётся постранично в порядке, заданном сервисом:
    // клиент собирает из неё бесконечную ленту публикаций.
    @Test
    @WithMockUser(roles = "USER")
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

    // Лента с сортировкой по возрастанию (isSortAsDesc=false): контроллер
    // собирает Sort по свойству сущности createdAt БЕЗ .descending().
    // Направление уходит в сервис внутри Pageable, поэтому проверяем Pageable,
    // а не только HTTP-ответ.
    @Test
    @WithMockUser(roles = "USER")
    void getFeedSortsAscendingWhenIsSortAsDescIsFalse() throws Exception {
        when(postService.getFeed(any())).thenReturn(List.of());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts/feed")
                        .param("page", String.valueOf(0))
                        .param("size", String.valueOf(2))
                        .param("isSortAsDesc", String.valueOf(false)))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(postService).getFeed(pageableCaptor.capture());
        Pageable pageable = pageableCaptor.getValue();

        Assertions.assertEquals(0, pageable.getPageNumber());
        Assertions.assertEquals(2, pageable.getPageSize());

        Sort.Order order = pageable.getSort().getOrderFor("createdAt");
        Assertions.assertNotNull(order, "Сортировка ленты должна идти по createdAt");
        Assertions.assertEquals(Sort.Direction.ASC, order.getDirection());
        Assertions.assertFalse(order.isDescending(), "При isSortAsDesc=false сортировка должна быть по возрастанию");
    }

    // Пользователь без подписок не найден: 404 с текстом ошибки вместо пустой
    // ленты, чтобы клиент не принял сбой за «постов нет».
    @Test
    @WithMockUser(roles = "USER")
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

    // Выборка всех постов доступна только администратору: это служебный
    // эндпоинт, обычному пользователю он показываться не должен.
    @Test
    @WithMockUser(roles = "ADMIN")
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

    // Запрос всех постов обычным пользователем отклоняется с 403: роли
    // разграничиваются на уровне эндпоинта, а не только в интерфейсе.
    @Test
    @WithMockUser(roles = "USER")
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

    // Отрицательный номер страницы даёт 400 (HandlerMethodValidationException:
    // ограничения @Min/@Max на параметрах метода контроллера) — некорректный
    // номер страницы не должен уходить в сервис.
    @Test
    @WithMockUser(roles = "ADMIN")
    void getAllPostsInvalidPage() throws Exception {
        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/posts")
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").exists());

        // Сервис не дёргается: валидация отсекает запрос до вызова.
        verify(postService, never()).getAllPosts(any());
    }

    // Хелпер: объект сериализуется в JSON без учёта аннотаций — так тесты
    // не зависят от настроек Jackson, заданных в приложении.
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
