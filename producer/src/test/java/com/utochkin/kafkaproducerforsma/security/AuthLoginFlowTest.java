package com.utochkin.kafkaproducerforsma.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Интеграционный тест настоящего логина.
 * <p>
 * Юнит-тесты авторизации подменяют AuthenticationManager, а @WebMvcTest-
 * слайсы — и сам сервис: из-за этого цепочка «BCrypt-хеш в БД ->
 * DaoAuthenticationProvider -> JwtUserDetailsService -> Authentication»
 * не проверялась НИ ОДНИМ тестом. Здесь всё настоящее: настоящая БД,
 * настоящий кодировщик паролей, настоящий менеджер аутентификации и
 * настоящий JWT-провайдер.
 * <p>
 * Проверяется ровно то, что ломается незаметно: пароль сверяется с
 * BCrypt-хешем (а не с открытым текстом), неверный пароль даёт 400, а
 * выданный access-токен действительно открывает защищённый эндпоинт.
 * <p>
 * Гарантия класса: логин не принимает неверный пароль, а выданный токен
 * действительно даёт доступ к защищённым эндпоинтам.
 */
@AutoConfigureMockMvc
class AuthLoginFlowTest extends BaseSpringTestFull {

    private static final String PASSWORD = "111";
    // Имена уникальны на каждый тест: интеграционные тесты делят одну БД
    // (контейнер postgres из профиля "it"), а имя пользователя уникально.
    private static final AtomicInteger COUNTER = new AtomicInteger();

    // MockMvc даёт @AutoConfigureMockMvc (Spring Boot поднимает
    // standalone-конфигурацию MVC), но IDEA не анализирует эту аннотацию
    // и считает, что бина нет, — отключаем это ложное предупреждение.
    @Autowired
    //noinspection SpringJavaInjectionPointsAutowiringInspection
    private MockMvc mockMvc;
    @Autowired
    private AuthService authService;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String userName;

    // Подготовка пользователя перед каждым тестом: в БД уже лежит BCrypt-хеш
    // пароля, поэтому логин идёт по настоящей цепочке сверки пароля.
    @BeforeEach
    void registerUser() {
        userName = "Login" + COUNTER.incrementAndGet();
        authService.register(RegisterRequest.builder()
                .name(userName)
                .password(PASSWORD)
                .email(userName + "@test.local")
                .build());
    }

    // Тело запроса логина: JSON в формате LoginRequest, который ждёт
    // настоящий контроллер.
    private String loginBody(String name, String password) throws Exception {
        return new ObjectMapper().writeValueAsString(
                LoginRequest.builder().name(name).password(password).build());
    }

    // Логин настоящим HTTP-запросом и разбор ответа в TokenResponse: так
    // проверяется контракт эндпоинта логина целиком, а не только сервис.
    private TokenResponse loginAndReadTokens(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .content(loginBody(name, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();
        return new ObjectMapper().readValue(result.getResponse().getContentAsString(), TokenResponse.class);
    }

    // В БД лежит BCrypt-хеш, а не открытый пароль: иначе сверка пароля
    // в DaoAuthenticationProvider была бы сравнением открытого текста.
    @Test
    void registerStoresBcryptHashInsteadOfPlainPassword() {
        String hash = jdbcTemplate.queryForObject(
                "select password from users where name = ?", String.class, userName);

        Assertions.assertNotNull(hash);
        Assertions.assertNotEquals(PASSWORD, hash, "Пароль не должен храниться открытым текстом");
        Assertions.assertTrue(hash.startsWith("$2"), "Ожидался BCrypt-хеш, получено: " + hash);
    }

    // Успешный логин: настоящая сверка пароля с хешем в БД, настоящая
    // выдача токенов. Access-токен — рабочий, refresh — тоже.
    @Test
    void loginWithCorrectPasswordReturnsWorkingTokens() throws Exception {
        TokenResponse tokens = loginAndReadTokens(userName);

        Assertions.assertEquals(userName, tokens.getName());
        Assertions.assertNotNull(tokens.getId());
        Assertions.assertTrue(jwtTokenProvider.validateAccessToken(tokens.getAccessToken()),
                "Выданный access-токен должен проходить проверку");
        Assertions.assertTrue(jwtTokenProvider.validateToken(tokens.getRefreshToken(), "refresh"),
                "Выданный refresh-токен должен проходить проверку");
    }

    // Неверный пароль: сверка не проходит -> доменная ошибка -> 400.
    @Test
    void loginWithWrongPasswordReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .content(loginBody(userName, "wrong-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageError").value("Неверное имя пользователя и/или пароль"));
    }

    // Неизвестное имя: пользователя нет -> тот же 400 (без утечки того,
    // существует ли аккаунт).
    @Test
    void loginWithUnknownNameReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .content(loginBody("NoSuchUser" + COUNTER.incrementAndGet(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageError").value("Неверное имя пользователя и/или пароль"));
    }

    // Токен из логина действительно открывает защищённый эндпоинт: без
    // токена — 401, с токеном запрос доходит до контроллера (поста с
    // таким id нет, поэтому 404, а не 401).
    @Test
    void accessTokenOpensProtectedEndpoint() throws Exception {
        mockMvc.perform(get("/api/v1/posts/999999"))
                .andExpect(status().isUnauthorized());

        TokenResponse tokens = loginAndReadTokens(userName);

        mockMvc.perform(get("/api/v1/posts/999999")
                        .header("Authorization", "Bearer " + tokens.getAccessToken()))
                .andExpect(status().isNotFound());
    }

    // Обмен refresh-токена на новую пару токенов. Тело запроса — объект
    // с полем refreshToken.
    @Test
    void refreshTokenExchangesForNewTokens() throws Exception {
        TokenResponse tokens = loginAndReadTokens(userName);

        MvcResult result = mockMvc.perform(post("/api/v1/auth/refresh")
                        .content("{\"refreshToken\": \"" + tokens.getRefreshToken() + "\"}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();

        TokenResponse refreshed = new ObjectMapper()
                .readValue(result.getResponse().getContentAsString(), TokenResponse.class);
        Assertions.assertTrue(jwtTokenProvider.validateAccessToken(refreshed.getAccessToken()));
        Assertions.assertTrue(jwtTokenProvider.validateToken(refreshed.getRefreshToken(), "refresh"));
    }

    // Мусорный refresh-токен -> 403, а не 500.
    @Test
    void refreshWithGarbageTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .content("{\"refreshToken\": \"not-a-jwt\"}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }
}
