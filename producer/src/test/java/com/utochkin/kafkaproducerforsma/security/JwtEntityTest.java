package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import java.util.List;

/**
 * Представление пользователя для Spring Security: JwtEntity собирает
 * UserDetails из сущности БД.
 *
 * Конвертация из сущности БД и набор флагов UserDetails проверяются
 * отдельно: JwtEntity.from вызывается только из JwtUserDetailsService,
 * поэтому иначе эти строки остались бы без теста.
 *
 * Гарантия класса: в аутентификацию попадают те же поля, что и в БД, а роль
 * доходит до проверки доступа в неизменённом виде.
 */
class JwtEntityTest {

    // Пользователь из БД: эталонные данные для конвертации в JwtEntity.
    private User user() {
        return User.builder()
                .id(7L)
                .name("Sergey")
                .password("hash")
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();
    }

    // Все поля пользователя БД переносятся в JwtEntity без потерь.
    @Test
    void fromUserCopiesAllFields() {
        JwtEntity entity = JwtEntity.from(user());

        Assertions.assertEquals(7L, entity.getId());
        Assertions.assertEquals("Sergey", entity.getUsername());
        Assertions.assertEquals("sergistan.utochkin@yandex.ru", entity.getEmail());
        Assertions.assertEquals("hash", entity.getPassword());
        Assertions.assertEquals(Role.ROLE_USER, entity.getRole());
    }

    // Роль отдаётся как GrantedAuthority с тем же именем — так её ищет
    // hasRole("ADMIN") в цепочке авторизации.
    @Test
    void authoritiesContainRoleAuthority() {
        JwtEntity user = JwtEntity.from(user());
        JwtEntity admin = JwtEntity.from(User.builder().id(8L).name("Admin").role(Role.ROLE_ADMIN).build());

        Assertions.assertEquals(List.of("ROLE_USER"),
                user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
        Assertions.assertEquals(List.of("ROLE_ADMIN"),
                admin.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    // Флаги UserDetails всегда истинны: блокировки и «истёкший» аккаунт
    // в приложении не предусмотрены.
    @Test
    void accountFlagsAreAlwaysTrue() {
        JwtEntity entity = JwtEntity.from(user());

        Assertions.assertTrue(entity.isAccountNonExpired());
        Assertions.assertTrue(entity.isAccountNonLocked());
        Assertions.assertTrue(entity.isCredentialsNonExpired());
        Assertions.assertTrue(entity.isEnabled());
    }
}
