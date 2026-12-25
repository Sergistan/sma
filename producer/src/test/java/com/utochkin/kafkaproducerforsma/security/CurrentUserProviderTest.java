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
 *
 * Гарантия класса: текущий пользователь всегда разрешается в сущность БД по
 * имени из контекста, а отсутствие аккаунта даёт понятную доменную ошибку.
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

    // Очистка thread-local SecurityContextHolder: мок-контекст, оставшийся
    // после теста, «протекает» в тесты, идущие позже в том же потоке.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Пользователь найден по имени из security-контекста: компонент отдаёт
    // именно ту сущность БД, которая лежит под этим именем.
    @Test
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

    // Пользователя нет в БД -> UserNotFoundException (HTTP 404): вызывающий
    // узнаёт, что аккаунта не существует, а не получает пустой ответ.
    @Test
    void currentUserNotFound() {
        doReturn("Ghost").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName("Ghost")).thenReturn(Optional.empty());

        Assertions.assertThrows(UserNotFoundException.class, () -> currentUserProvider.currentUser());
    }
}
