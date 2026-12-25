package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.common.entity.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Утилиты доступа к текущему аутентифицированному пользователю.
 * <p>
 * Единственный источник правды о текущем пользователе — security-контекст,
 * куда JWT-фильтр (REST) и STOMP-интерцептор (WebSocket) кладут
 * Authentication, собранный из claims токена. Имя, роль и права читаются
 * оттуда же, поэтому проверка прав в сервисах и @PreAuthorize смотрят на одно
 * и то же значение.
 * <p>
 * Роль берётся ИЗ ТОКЕНА, а не из БД: stateless-JWT не ходит в базу на
 * каждый запрос, поэтому изменение роли в БД отражается только на новых
 * токенах (access-токен живёт 30 минут). Это осознанная цена отказа от
 * похода в БД: администратор, которому сменили роль, сохраняет права до
 * истечения своего access-токена.
 */
public final class SecurityUtils {

    // Приватный конструктор: класс утилитный, экземпляры не создаются.
    private SecurityUtils() {
    }

    // Имя текущего пользователя из security-контекста (JWT-фильтр кладёт его туда
    // после проверки токена; в WebSocket-пути то же имя приносит Principal).
    // Если аутентификации нет (запрос без токена, тест, слушатель события вне
    // запроса) — бросается AuthenticationCredentialsNotFoundException, а не
    // NullPointerException: обработчик переводит её в понятный 401.
    public static String currentUsername() {
        return currentAuthentication().getName();
    }

    // Есть ли у текущего пользователя указанная роль. Роль приходит из claim
    // "role" токена (JwtEntity -> GrantedAuthority), поэтому ответ совпадает
    // с тем, что проверяет @PreAuthorize("hasRole(...)").
    public static boolean hasRole(Role role) {
        String authority = role.name();
        return currentAuthentication().getAuthorities().stream()
                .anyMatch(grantedAuthority -> authority.equals(grantedAuthority.getAuthority()));
    }

    // Текущая аутентификация из контекста; её отсутствие — это не анонимный
    // пользователь, а ошибка вызова: бросаем исключение Spring Security,
    // которое переводится в 401.
    private static Authentication currentAuthentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Запрос без аутентификации: в контексте безопасности нет пользователя");
        }
        return authentication;
    }
}
