package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.common.entity.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.mockito.Mockito.doReturn;

/**
 * Юнит-тесты утилит доступа к текущему пользователю: имя и роль читаются
 * из security-контекста (туда их кладёт JWT-фильтр), а отсутствие
 * аутентификации — это не NullPointerException, а понятное исключение
 * Spring Security, которое переводится в 401.
 * <p>
 * Гарантия класса: сервисы получают одно и то же имя и одну и ту же роль,
 * а «пользователя нет» отличается от «пользователь без прав».
 */
@ExtendWith(MockitoExtension.class)
class SecurityUtilsTest {

    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;

    // Очистка thread-local SecurityContextHolder: мок-контекст, оставшийся
    // после теста, «протекает» в тесты, идущие позже в том же потоке.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Имя текущего пользователя — из аутентификации в контексте.
    @Test
    void currentUsernameFromContext() {
        doReturn("Sergey").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertEquals("Sergey", SecurityUtils.currentUsername());
    }

    // Аутентификации нет (запрос без токена, тест, слушатель события) —
    // исключение Spring Security, а не NPE: вызывающий получает 401,
    // а не 500 «Внутренняя ошибка сервера».
    @Test
    void currentUsernameWithoutAuthenticationThrows() {
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());

        Assertions.assertThrows(AuthenticationCredentialsNotFoundException.class,
                SecurityUtils::currentUsername);
    }

    // Роль из токена: ROLE_ADMIN распознаётся, ROLE_USER — нет.
    @Test
    void hasRoleReadsAuthorities() {
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))).when(authentication).getAuthorities();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertTrue(SecurityUtils.hasRole(Role.ROLE_ADMIN));
        Assertions.assertFalse(SecurityUtils.hasRole(Role.ROLE_USER));
    }

    // Пустой набор прав — это «не админ», а не «неизвестно»: проверка
    // не должна молча считать пользователя администратором.
    @Test
    void hasRoleWithEmptyAuthoritiesIsFalse() {
        doReturn(List.of()).when(authentication).getAuthorities();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertFalse(SecurityUtils.hasRole(Role.ROLE_ADMIN));
    }

    // Без аутентификации роль тоже неизвестна — и об этом честно сообщает
    // исключение, а не «false, значит не админ» (которое скрыло бы
    // отсутствие токена).
    @Test
    void hasRoleWithoutAuthenticationThrows() {
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());

        Assertions.assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> SecurityUtils.hasRole(Role.ROLE_ADMIN));
    }
}
