package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.request.JwtRequest;
import com.utochkin.kafkaproducerforsma.dto.response.JwtResponse;

/**
 * Контракт аутентификации: выдача и обновление JWT-пар токенов.
 */
public interface AuthService {

    // Логин по имени и паролю; возвращает пару access/refresh токенов.
    JwtResponse login (JwtRequest jwtRequest);

    // Обмен refresh-токена на новую пару токенов.
    JwtResponse refresh(String refreshToken);

}
