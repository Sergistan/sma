package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты общей проверки прав администратора: решение принимается
 * одним запросом existsByNameAndRole, а не сравнением со списком всех
 * имён администраторов.
 *
 * Гарантия класса: доступ администратора подтверждается ролью из БД,
 * поэтому посторонний получает отказ, а решение не зависит от списка
 * администраторов, зашитого в коде.
 */
@ExtendWith(MockitoExtension.class)
class AdminAccessCheckerTest {

    @InjectMocks
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private UserRepository userRepository;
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

    // Администратор проходит проверку: роль подтверждена запросом
    // existsByNameAndRole, поэтому ForbiddenException не бросается.
    @Test
    void adminAllowed() {
        doReturn("Tom").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.existsByNameAndRole("Tom", Role.ROLE_ADMIN)).thenReturn(true);

        Assertions.assertDoesNotThrow(() -> adminAccessChecker.checkAdminAccess());
    }

    // Не-администратор отклоняется: роль не подтверждена, поэтому
    // бросается ForbiddenException (HTTP 403) вместо успешного ответа.
    @Test
    void notAdminForbidden() {
        doReturn("Sergey").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.existsByNameAndRole("Sergey", Role.ROLE_ADMIN)).thenReturn(false);

        Assertions.assertThrows(ForbiddenException.class, () -> adminAccessChecker.checkAdminAccess());
    }
}
