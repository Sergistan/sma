package com.utochkin.kafkaproducerforsma.security;

import org.springframework.security.core.context.SecurityContextHolder;

/** Утилиты доступа к текущему аутентифицированному пользователю. */
public final class SecurityUtils {

    // Приватный конструктор: класс утилитный, экземпляры не создаются.
    private SecurityUtils() {
    }

    // Имя текущего пользователя из security-контекста (JWT-фильтр кладёт его туда
    // после проверки токена; в WebSocket-пути то же имя приносит Principal).
    public static String currentUsername() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }
}
