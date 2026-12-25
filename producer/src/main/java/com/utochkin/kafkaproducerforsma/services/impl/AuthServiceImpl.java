package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.InvalidCredentialsException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.User;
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
        User user = userMapper.toEntity(request);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        UserResponse response = userMapper.toResponse(userRepository.save(user));
        // Пароль в лог не попадает: только назначенный БД id и имя.
        log.info("Зарегистрирован пользователь id={} ({})", user.getId(), user.getName());
        return response;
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
