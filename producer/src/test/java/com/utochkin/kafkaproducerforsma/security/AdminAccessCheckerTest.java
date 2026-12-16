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

    // SecurityContextHolder — thread-local: мок-контекст, оставленный после
    // теста, «протекает» в тесты, идущие позже в том же потоке (например,
    // JwtTokenFilter пишет аутентификацию в мок, и она теряется). Чистим.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    // Администратор проходит проверку без исключения.
    void adminAllowed() {
        doReturn("Tom").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.existsByNameAndRole("Tom", Role.ROLE_ADMIN)).thenReturn(true);

        Assertions.assertDoesNotThrow(() -> adminAccessChecker.checkAdminAccess());
    }

    @Test
    // Не-администратор -> Forbidden.
    void notAdminForbidden() {
        doReturn("Sergey").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.existsByNameAndRole("Sergey", Role.ROLE_ADMIN)).thenReturn(false);

        Assertions.assertThrows(ForbiddenException.class, () -> adminAccessChecker.checkAdminAccess());
    }
}
