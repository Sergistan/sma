package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.mockito.Mockito.when;

/**
 * Мост между Spring Security и пользователями приложения: по имени
 * достаёт пользователя БД и отдаёт его как UserDetails.
 *
 * Это единственное место, где BCrypt-хеш пароля из БД попадает в
 * Authentication при логине, поэтому конвертация User -> JwtEntity
 * проверяется отдельно.
 *
 * Гарантия класса: пароль сверяется по хешу из БД, а неизвестный
 * пользователь даёт исключение Spring Security, а не 500.
 */
@ExtendWith(MockitoExtension.class)
class JwtUserDetailsServiceTest {

    @InjectMocks
    private JwtUserDetailsService userDetailsService;
    @Mock
    private UserService userService;

    // Пользователь с BCrypt-хешем пароля: хеш должен попасть в UserDetails
    // целиком — именно по нему идёт сверка пароля при логине.
    private User user() {
        return User.builder()
                .id(1L)
                .name("Sergey")
                .password("$2a$12$uhKy.MGqmfYcgbkTd3ZR.eyXKVrU3gm0epHhSy6cfXzydbX4n3Ws2")
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();
    }

    // Пользователь БД превращается в JwtEntity: все поля переносятся,
    // включая хеш пароля — он нужен DaoAuthenticationProvider для сверки.
    @Test
    void loadUserByUsernameReturnsJwtEntityWithUserData() {
        User user = user();
        when(userService.findByName("Sergey")).thenReturn(user);

        UserDetails details = userDetailsService.loadUserByUsername("Sergey");

        Assertions.assertInstanceOf(JwtEntity.class, details);
        JwtEntity entity = (JwtEntity) details;
        Assertions.assertEquals(1L, entity.getId());
        Assertions.assertEquals("Sergey", entity.getUsername());
        Assertions.assertEquals("sergistan.utochkin@yandex.ru", entity.getEmail());
        Assertions.assertEquals(user.getPassword(), entity.getPassword());
        Assertions.assertEquals(Role.ROLE_USER, entity.getRole());
    }

    // Неизвестное имя: доменное «пользователь не найден» переводится в
    // исключение Spring Security (UsernameNotFoundException) — логин
    // отвечает 400, а не 500.
    @Test
    void loadUserByUsernameTranslatesNotFoundToSecurityException() {
        when(userService.findByName("Unknown")).thenThrow(new UserNotFoundException());

        Assertions.assertThrows(UsernameNotFoundException.class,
                () -> userDetailsService.loadUserByUsername("Unknown"));
    }
}
