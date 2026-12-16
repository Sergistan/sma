package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.config.AppConfig;
import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.InvalidCredentialsException;
import com.utochkin.kafkaproducerforsma.exceptions.ExceptionControllerAdvice;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.impl.AuthServiceImpl;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.MapperFeature;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@ExtendWith(MockitoExtension.class)
@Import(AppConfig.class)
class AuthControllerTest {
    private MockMvc mvc;
    @Autowired
    private AuthController authController;
    @MockBean
    private AuthServiceImpl authService;
    // Слайс @WebMvcTest не создаёт настоящий JwtTokenProvider (нет его зависимостей),
    // поэтому мокаем — фильтр получит его и не будет ломать контекст.
    @MockBean
    private JwtTokenProvider jwtTokenProvider;
    @MockBean
    private MinioClient rustfsClient;
    @MockBean
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .standaloneSetup(authController)
                .setControllerAdvice(new ExceptionControllerAdvice())
                .alwaysDo(print())
                .build();
    }

    @Test
    // Успешный логин возвращает пару токенов.
    void login() throws Exception {
        LoginRequest jwtRequest = LoginRequest.builder().name("Sergey").password("111").build();

        TokenResponse jwtResponse = new TokenResponse(1L, jwtRequest.getName(), "TOKEN_USER1", "REFRESH_TOKEN_USER1");

        when(authService.login(jwtRequest)).thenReturn(jwtResponse);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/login")
                        .content(asJsonString(jwtRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1L))
                .andExpect(MockMvcResultMatchers.jsonPath("$.name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.accessToken").value("TOKEN_USER1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.refreshToken").value("REFRESH_TOKEN_USER1"));
    }

    @Test
    // Неверные учётные данные -> 400 с текстом ошибки.
    void loginBadCredentials() throws Exception {
        LoginRequest jwtRequest = LoginRequest.builder().name("S").password("1").build();

        doThrow(new InvalidCredentialsException()).when(authService).login(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/login")
                        .content(asJsonString(jwtRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Неверное имя пользователя и/или пароль"));
    }

    @Test
    // Успешная регистрация возвращает DTO пользователя.
    void register() throws Exception {
        RegisterRequest userDto = RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        UserResponse userDtoCreated = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        // Сервис сразу возвращает DTO: маппинг лежит в AuthServiceImpl.
        when(authService.register(any())).thenReturn(userDtoCreated);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/register")
                        .content(asJsonString(userDto))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1L))
                .andExpect(MockMvcResultMatchers.jsonPath("$.name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.email").value("sergistan.utochkin@yandex.ru"));
    }

    @Test
    // Регистрация с существующим именем -> 400 (unique-констрейнт в БД).
    void registerDuplicateName() throws Exception {
        RegisterRequest userDto = RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        doThrow(new BadInputDataException("Пользователь с именем Sergey уже существует")).when(authService).register(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/register")
                        .content(asJsonString(userDto))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Пользователь с именем Sergey уже существует"));
    }

    @Test
    // Валидный refresh-токен -> новая пара токенов.
    void refresh() throws Exception {
        TokenResponse refreshTokenResponse = new TokenResponse(1L, "Sergey", "TOKEN_USER1", "NEW_REFRESH_TOKEN_USER1");

        when(authService.refresh("REFRESH_TOKEN_USER1")).thenReturn(refreshTokenResponse);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/refresh")
                        .content("REFRESH_TOKEN_USER1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1L))
                .andExpect(MockMvcResultMatchers.jsonPath("$.name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.accessToken").value("TOKEN_USER1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.refreshToken").value("NEW_REFRESH_TOKEN_USER1"));
    }

    @Test
    // Невалидный refresh-токен -> 403.
    void refreshAccessDenied() throws Exception {
        doThrow(new ForbiddenException("Доступ запрещён")).when(authService).refresh(anyString());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/auth/refresh")
                        .content("REFRESH_TOKEN_USER1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Доступ запрещён"));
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