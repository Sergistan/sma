package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты общего компонента текущего пользователя: имя берётся из
 * security-контекста, сущность — из БД.
 */
@ExtendWith(MockitoExtension.class)
class CurrentUserProviderTest {

    @InjectMocks
    private CurrentUserProvider currentUserProvider;
    @Mock
    private UserRepository userRepository;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;
    PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // SecurityContextHolder — thread-local: мок-контекст, оставленный после
    // теста, «протекает» в тесты, идущие позже в том же потоке. Чистим.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    // Пользователь найден по имени из security-контекста.
    void currentUser() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        doReturn(user.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user.getName())).thenReturn(Optional.of(user));

        Assertions.assertEquals(user, currentUserProvider.currentUser());
    }

    @Test
    // Пользователя нет в БД -> UserNotFoundException (HTTP 404).
    void currentUserNotFound() {
        doReturn("Ghost").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName("Ghost")).thenReturn(Optional.empty());

        Assertions.assertThrows(UserNotFoundException.class, () -> currentUserProvider.currentUser());
    }
}
