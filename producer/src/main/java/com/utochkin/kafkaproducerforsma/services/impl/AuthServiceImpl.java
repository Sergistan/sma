package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.InvalidCredentialsException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.common.entity.User;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Сервис аутентификации: регистрация, логин с проверкой пароля и обновление JWT-пар.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final AuthenticationManager authenticationManager;
    private final UserService userService;
    private final JwtTokenProvider jwtTokenProvider;
    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    // Регистрация: пароль хешируется BCrypt, роль всегда ROLE_USER.
    @Transactional
    @Override
    public UserResponse register(RegisterRequest request) {
        // Уникальность users.name в БД: проверяем заранее и отдаём 400 вместо 500.
        if (userRepository.findByName(request.getName()).isPresent()) {
            throw new BadInputDataException(String.format("Пользователь с именем %s уже существует", request.getName()));
        }
        // Уникальность users.email проверяется так же: без этой проверки повторная
        // регистрация с той же почтой роняла бы транзакцию на ограничении UNIQUE
        // (DataIntegrityViolationException) и клиент получил бы 500 вместо 400.
        String email = normalizeEmail(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new BadInputDataException(String.format("Пользователь с email %s уже существует", email));
        }
        User user = userMapper.toEntity(request);
        // Почта сохраняется в нормализованном виде (нижний регистр, без
        // пробелов): иначе «Tom@ya.com» и «tom@ya.com» были бы разными
        // адресами при единственной колонке users.email UNIQUE.
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        UserResponse response = userMapper.toResponse(userRepository.save(user));
        // Пароль в лог не попадает: только назначенный БД id и имя.
        log.info("Зарегистрирован пользователь id={} ({})", user.getId(), user.getName());
        return response;
    }

    // Нормализация почты: обрезка пробелов и нижний регистр. locale ROOT —
    // чтобы правило не зависело от локали сервера (в «турецкой» локали
    // заглавная I превратилась бы в точку с точкой).
    // Пустая почта — ошибка запроса (400): на границе REST её отсекает
    // валидация DTO, но сервис должен быть безопасен и при прямом вызове.
    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new BadInputDataException("Email не должен быть пустым.");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    // Логин: AuthenticationManager сверяет пароль с BCrypt-хешем в БД.
    // Ловим именно Spring-овский BadCredentialsException (неверное имя/пароль)
    // и переводим его в InvalidCredentialsException -> HTTP 400 с понятным текстом.
    @Override
    public TokenResponse login(LoginRequest loginRequest) {
        TokenResponse tokenResponse = new TokenResponse();
        try {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(loginRequest.getName(), loginRequest.getPassword()));
        } catch (BadCredentialsException e) {
            log.warn("Неудачная попытка входа под именем {}", loginRequest.getName());
            throw new InvalidCredentialsException();
        }
        User user = userService.findByName(loginRequest.getName());
        tokenResponse.setId(user.getId());
        tokenResponse.setName(user.getName());
        tokenResponse.setAccessToken(jwtTokenProvider.createAccessToken(user.getId(), user.getName(), user.getRole()));
        tokenResponse.setRefreshToken(jwtTokenProvider.createRefreshToken(user.getId(), user.getName()));
        log.info("Пользователь id={} ({}) вошёл в систему", user.getId(), user.getName());
        return tokenResponse;
    }

    // Обмен refresh-токена на новую пару; валидацию типа токена делает JwtTokenProvider.
    @Override
    public TokenResponse refresh(String refreshToken) {
        return jwtTokenProvider.refreshUserTokens(refreshToken);
    }
}
