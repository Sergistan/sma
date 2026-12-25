package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.common.entity.Role;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Интеграционная матрица безопасности: проверяет правила AppConfig на
 * настоящем фильтре JWT и настоящих данных (пользователи из liquibase-сидов).
 * Проверяемые правила: аноним -> 401, USER на админ-эндпоинте -> 403,
 * ADMIN -> 200, публичные пути (swagger, health) открыты без токена.
 * <p>
 * Гарантия класса: правила доступа в цепочке безопасности совпадают с
 * задуманными для каждой роли и для анонимного клиента.
 */
@AutoConfigureMockMvc
public class SecurityMatrixTest extends BaseSpringTestFull {

    // MockMvc здесь даёт @AutoConfigureMockMvc (Spring Boot поднимает
    // standalone-конфигурацию MVC), но IDEA не анализирует эту аннотацию
    // и считает, что бина нет, — отключаем это ложное предупреждение.
    @Autowired
    //noinspection SpringJavaInjectionPointsAutowiringInspection
    private MockMvc mvc;
    @Autowired
    private JwtTokenProvider tokenProvider;

    // Защищённый эндпоинт без токена -> 401 (запрос остаётся анонимным).
    @Test
    void protectedEndpointWithoutTokenIsUnauthorized() throws Exception {
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/id-by-username").param("username", "Sergey"))
                .andReturn();
        Assertions.assertEquals(401, result.getResponse().getStatus());
    }

    // Мусор в Bearer-токене не роняет запрос: он тоже остаётся анонимным -> 401.
    @Test
    void protectedEndpointWithGarbageTokenIsUnauthorized() throws Exception {
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/id-by-username").param("username", "Sergey")
                        .header("Authorization", "Bearer not-a-jwt"))
                .andReturn();
        Assertions.assertEquals(401, result.getResponse().getStatus());
    }

    // Роль USER на админ-эндпоинте -> 403: авторизация по роли работает,
    // привилегии администратора обычному пользователю не выдаются.
    @Test
    void adminEndpointWithUserTokenIsForbidden() throws Exception {
        String accessToken = tokenProvider.createAccessToken(1L, "Sergey", Role.ROLE_USER);
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users")
                        .header("Authorization", "Bearer " + accessToken))
                .andReturn();
        Assertions.assertEquals(403, result.getResponse().getStatus());
    }

    // Роль ADMIN на админ-эндпоинте -> 200: доступ к админ-разделу
    // открывается именно за роль, а не за любым валидным токеном.
    @Test
    void adminEndpointWithAdminTokenIsOk() throws Exception {
        String accessToken = tokenProvider.createAccessToken(4L, "Tom", Role.ROLE_ADMIN);
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users")
                        .header("Authorization", "Bearer " + accessToken))
                .andReturn();
        Assertions.assertEquals(200, result.getResponse().getStatus());
    }

    // Обычный пользователь со своим токеном проходит на защищённый эндпоинт.
    @Test
    void protectedEndpointWithUserTokenIsOk() throws Exception {
        String accessToken = tokenProvider.createAccessToken(1L, "Sergey", Role.ROLE_USER);
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/id-by-username").param("username", "Sergey")
                        .header("Authorization", "Bearer " + accessToken))
                .andReturn();
        Assertions.assertEquals(200, result.getResponse().getStatus());
    }

    // Публичные пути не требуют токена: OpenAPI-контракт, Swagger UI и health.
    @Test
    void publicPathsAreAvailableWithoutToken() throws Exception {
        MvcResult apiDocs = mvc.perform(MockMvcRequestBuilders
                        .get("/v3/api-docs"))
                .andReturn();
        Assertions.assertEquals(200, apiDocs.getResponse().getStatus());

        // Входная точка Swagger: редирект на /swagger-ui/index.html. 401 значил бы,
        // что она перекрыта security (паттерн /swagger-ui/** её не покрывает).
        MvcResult swaggerUiRedirect = mvc.perform(MockMvcRequestBuilders
                        .get("/swagger-ui.html"))
                .andReturn();
        Assertions.assertEquals(302, swaggerUiRedirect.getResponse().getStatus());

        MvcResult swaggerUi = mvc.perform(MockMvcRequestBuilders
                        .get("/swagger-ui/index.html"))
                .andReturn();
        Assertions.assertEquals(200, swaggerUi.getResponse().getStatus());

        MvcResult health = mvc.perform(MockMvcRequestBuilders
                        .get("/actuator/health"))
                .andReturn();
        Assertions.assertEquals(200, health.getResponse().getStatus());

        // Стартовая страница чата (view start.html из templates/): 500 значил
        // бы, что Thymeleaf не находит шаблон.
        MvcResult startPage = mvc.perform(MockMvcRequestBuilders
                        .get("/start"))
                .andReturn();
        Assertions.assertEquals(200, startPage.getResponse().getStatus());
    }
}
