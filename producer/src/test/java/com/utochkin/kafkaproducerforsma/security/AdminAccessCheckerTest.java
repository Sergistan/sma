package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.mockito.Mockito.doReturn;

/**
 * Юнит-тесты общей проверки прав администратора: решение принимается по роли
 * из JWT (claim "role" -> GrantedAuthority в security-контексте), без запроса
 * в БД.
 * <p>
 * Гарантия класса: доступ администратора подтверждается ролью из токена,
 * поэтому посторонний получает отказ, а проверка не расходится с тем, что
 * проверяет @PreAuthorize("hasRole('ADMIN')").
 */
@ExtendWith(MockitoExtension.class)
class AdminAccessCheckerTest {

    @InjectMocks
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;

    // Очистка thread-local SecurityContextHolder: мок-контекст, оставшийся
    // после теста, «протекает» в тесты, идущие позже в том же потоке
    // (например, JwtTokenFilter пишет аутентификацию в мок, и она теряется).
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Администратор проходит проверку: в токене роль ROLE_ADMIN, поэтому
    // ForbiddenException не бросается.
    @Test
    void adminAllowed() {
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))).when(authentication).getAuthorities();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertDoesNotThrow(() -> adminAccessChecker.checkAdminAccess());
    }

    // Не-администратор отклоняется: в токене обычная роль, поэтому
    // бросается ForbiddenException (HTTP 403) вместо успешного ответа.
    @Test
    void notAdminForbidden() {
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_USER"))).when(authentication).getAuthorities();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertThrows(ForbiddenException.class, () -> adminAccessChecker.checkAdminAccess());
    }

    // Пользователь без роли в токене (пустой набор прав) — тоже не админ:
    // проверка не должна считать «роль неизвестна» за «роль админа».
    @Test
    void emptyAuthoritiesForbidden() {
        doReturn(List.of()).when(authentication).getAuthorities();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        Assertions.assertThrows(ForbiddenException.class, () -> adminAccessChecker.checkAdminAccess());
    }
}
