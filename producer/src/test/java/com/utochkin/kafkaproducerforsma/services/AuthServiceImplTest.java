package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.InvalidCredentialsException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.impl.AuthServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @InjectMocks
    private AuthServiceImpl authService;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private UserService userService;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserMapper userMapper;
    @Mock
    private PasswordEncoder passwordEncoder;

    private User user1;
    private LoginRequest loginRequest;
    private TokenResponse tokenResponse;

    // Настоящий BCrypt — только для пароля в тестовых данных user1.
    private final PasswordEncoder bcrypt = new BCryptPasswordEncoder();
    private UsernamePasswordAuthenticationToken usernamePasswordAuthenticationToken;

    @BeforeEach
    void setUp() {
        user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(bcrypt.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        loginRequest = LoginRequest.builder()
                .name("Sergey")
                .password("111")
                .build();

        tokenResponse = new TokenResponse(user1.getId(), user1.getName(), "TOKEN_USER1", "REFRESH_TOKEN_USER1");

        usernamePasswordAuthenticationToken = new UsernamePasswordAuthenticationToken(loginRequest.getName(), loginRequest.getPassword());
    }


    // Успешная регистрация: пароль хешируется BCrypt.
    @Test
    void register() {
        RegisterRequest request = RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        doReturn(Optional.empty()).when(userRepository).findByName(request.getName());
        doReturn(user).when(userMapper).toEntity(request);
        doReturn("qwerty123").when(passwordEncoder).encode(request.getPassword());
        user.setPassword("qwerty123");

        UserResponse userCreated = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        doReturn(user).when(userRepository).save(user);
        doReturn(userCreated).when(userMapper).toResponse(user);
        Assertions.assertEquals(userCreated, authService.register(request));
    }

    // Регистрация с существующим именем -> 400 (BadInputDataException), сохранения не происходит.
    @Test
    void registerDuplicateName() {
        RegisterRequest request = RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        doReturn(Optional.of(user1)).when(userRepository).findByName(request.getName());

        Assertions.assertThrows(BadInputDataException.class, () -> authService.register(request));
        Mockito.verify(userRepository, Mockito.never()).save(Mockito.any(User.class));
    }

    // Успешный логин возвращает ожидаемую пару токенов.
    @Test
    void login() {
        doReturn(user1).when(userService).findByName(user1.getName());
        doReturn("TOKEN_USER1").when(jwtTokenProvider).createAccessToken(user1.getId(), user1.getName(), user1.getRole());
        doReturn("REFRESH_TOKEN_USER1").when(jwtTokenProvider).createRefreshToken(user1.getId(), user1.getName());
        Assertions.assertEquals(tokenResponse, authService.login(loginRequest));
        verify(authenticationManager, Mockito.times(1)).authenticate(usernamePasswordAuthenticationToken);
    }

    // Неверное имя: менеджер бросает Spring-овский BadCredentials -> InvalidCredentials.
    @Test
    void incorrectNameLogin() {
        LoginRequest incorrectLoginRequestName = LoginRequest.builder()
                .name("S")
                .password("111")
                .build();
        usernamePasswordAuthenticationToken = new UsernamePasswordAuthenticationToken(incorrectLoginRequestName.getName(), incorrectLoginRequestName.getPassword());
        doThrow(InvalidCredentialsException.class).when(authenticationManager).authenticate(usernamePasswordAuthenticationToken);
        Assertions.assertThrows(InvalidCredentialsException.class, () -> authService.login(incorrectLoginRequestName));
    }

    // Неверный пароль: та же цепочка Spring-исключение -> InvalidCredentials.
    @Test
    void incorrectNamePassword() {
        LoginRequest incorrectLoginRequestPassword = LoginRequest.builder()
                .name("Sergey")
                .password("1")
                .build();
        usernamePasswordAuthenticationToken = new UsernamePasswordAuthenticationToken(incorrectLoginRequestPassword.getName(), incorrectLoginRequestPassword.getPassword());
        doThrow(InvalidCredentialsException.class).when(authenticationManager).authenticate(usernamePasswordAuthenticationToken);
        Assertions.assertThrows(InvalidCredentialsException.class, () -> authService.login(incorrectLoginRequestPassword));
    }

    // Обмен refresh-токена на новую пару.
    @Test
    void refresh() {
        TokenResponse refreshTokenResponse = new TokenResponse(user1.getId(), user1.getName(), "TOKEN_USER1", "NEW_REFRESH_TOKEN_USER1");
        doReturn(refreshTokenResponse).when(jwtTokenProvider).refreshUserTokens("REFRESH_TOKEN_USER1");
        Assertions.assertEquals(refreshTokenResponse, authService.refresh("REFRESH_TOKEN_USER1"));
    }

    // Невалидный refresh-токен -> AccessDeniedException (403).
    @Test
    void refreshAccessDenied() {
        doThrow(ForbiddenException.class).when(jwtTokenProvider).refreshUserTokens(anyString());
        Assertions.assertThrows(ForbiddenException.class, () -> authService.refresh(anyString()));
    }

}
