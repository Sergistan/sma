package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;

/**
 * Контракт аутентификации: регистрация, выдача и обновление JWT-пар токенов.
 */
public interface AuthService {

    // Логин по имени и паролю; возвращает пару access/refresh токенов.
    TokenResponse login(LoginRequest loginRequest);

    // Регистрация нового пользователя (пароль хешируется внутри);
    // наружу отдаём ответ без пароля, сущность не покидает сервис.
    UserResponse register(RegisterRequest request);

    // Обмен refresh-токена на новую пару токенов.
    TokenResponse refresh(String refreshToken);

}
