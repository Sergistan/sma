package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.services.impl.PostServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.Mock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Кэш постов: @Cacheable на чтении, @CachePut на правке и @CacheEvict на
 * удалении работают согласованно.
 *
 * Гарантия класса: повторное чтение того же поста отдаёт из кэша тот же
 * объект, правка заменяет запись, а удаление выбрасывает её — иначе клиент
 * долго видел бы устаревшую версию поста.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class PostServiceCachingTest extends BaseSpringTestFull {

    @Autowired
    private PostServiceImpl postService;
    @Autowired
    private CacheManager cacheManager;
    // Хранилище картинок подменено: тест про кэш, а не про RustFS
    // (внешнее публичное хранилище недоступно — тесты не должны от него зависеть).
    @MockBean
    private ImageStorageService imageStorageService;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;

    // SecurityContextHolder — thread-local: контекст, оставленный после
    // теста, «протекает» в тесты, идущие позже в том же потоке. Чистим.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Первое чтение кладёт пост в кэш, второе берёт из кэша (тот же объект):
    // клиент не должен получать устаревшую версию поста.
    @Test
    @Sql("/create_post_for_test.sql")
    @Order(1)
    void getPost() {
        Cache cache = cacheManager.getCache("PostService::getPost");

        Assertions.assertNotNull(cache);
        Assertions.assertNull(cache.get("postId"));

        PostResponse result1 = postService.getPost(1111L);

        Cache.ValueWrapper valueWrapper = Objects.requireNonNull(cacheManager.getCache("PostService::getPost")).get(1111L);
        Assertions.assertNotNull(valueWrapper);
        PostResponse resultFromCache = (PostResponse) valueWrapper.get();

        Assertions.assertEquals(resultFromCache, result1);

        PostResponse result2 = postService.getPost(1111L);

        Assertions.assertEquals(resultFromCache, result2);

        Assertions.assertEquals(result1, result2);
    }

    // Аннотация @CachePut: обновление поста заменяет запись в кэше, иначе
    // читатели видели бы старую версию.
    @Test
    @Order(2)
    void updatePost() throws IOException {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Cache cache = cacheManager.getCache("PostService::getPost");

        Assertions.assertNotNull(cache);
        Assertions.assertNull(cache.get("postId"));

        PostResponse result1 = postService.getPost(1111L);

        Cache.ValueWrapper valueWrapper = Objects.requireNonNull(cacheManager.getCache("PostService::getPost")).get(1111L);
        Assertions.assertNotNull(valueWrapper);
        PostResponse resultFromCache = (PostResponse) valueWrapper.get();

        Assertions.assertEquals(resultFromCache, result1);

        PostRequest updatePostResponse = PostRequest.builder()
                .description("Update description")
                .message("Update message")
                .build();

        Path path = Paths.get("src/test/resources/picture_for_test.jpg");
        // Имя части — "file" (как в multipart-запросе контроллера),
        // исходное имя файла — picture_for_test.jpg.
        String name = "file";
        String originalFileName = "picture_for_test.jpg";
        String contentType = "image/jpg";
        byte[] content = Files.readAllBytes(path);

        MultipartFile multipartFile = new MockMultipartFile(name, originalFileName, contentType, content);

        // Мок хранилища: uploadImage возвращает имя, presigned-ссылка — адрес.
        when(imageStorageService.uploadImage(multipartFile)).thenReturn("cache-test-image");
        when(imageStorageService.getPresignedUrl(anyString()))
                .thenReturn("http://localhost:9000/images/cache-test-image");

        PostResponse postDto = postService.updatePost(1111L, updatePostResponse, multipartFile);

        Cache.ValueWrapper updateValueWrapper = Objects.requireNonNull(cacheManager.getCache("PostService::getPost")).get(1111L);
        Assertions.assertNotNull(updateValueWrapper);
        PostResponse updateResultFromCache = (PostResponse) updateValueWrapper.get();

        Assertions.assertEquals(updateResultFromCache, postDto);
        Assertions.assertNotEquals(resultFromCache, updateResultFromCache);
    }

    // Аннотация @CacheEvict: удаление поста выбрасывает запись из кэша,
    // иначе удалённый пост ещё читался бы из кэша.
    @Test
    @Order(3)
    void deletePost() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Cache cache = cacheManager.getCache("PostService::getPost");

        Assertions.assertNotNull(cache);
        Assertions.assertNull(cache.get("postId"));

        PostResponse result1 = postService.getPost(1111L);

        Cache.ValueWrapper valueWrapper = Objects.requireNonNull(cacheManager.getCache("PostService::getPost")).get(1111L);
        Assertions.assertNotNull(valueWrapper);
        PostResponse resultFromCache = (PostResponse) valueWrapper.get();

        Assertions.assertEquals(resultFromCache, result1);

        postService.deletePost(1111L);

        Assertions.assertNull(cache.get("postId"));
    }
}
