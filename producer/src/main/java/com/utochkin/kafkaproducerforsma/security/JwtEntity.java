package com.utochkin.kafkaproducerforsma.security;


import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Collections;

/**
 * Представление пользователя для Spring Security (UserDetails).
 * Роль конвертируется в GrantedAuthority с префиксом ROLE_.
 */
@Data
@Builder
@AllArgsConstructor
public class JwtEntity implements UserDetails {

    private Long id;
    private String name;
    private String email;
    private String password;
    private Role role;

    // Сущность пользователя БД -> JwtEntity (UserDetails для Security).
    public static JwtEntity from(final User user) {
        return new JwtEntity(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPassword(),
                user.getRole()
        );
    }


    // Права пользователя: единственная роль из БД в виде GrantedAuthority.
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return Collections.singletonList(new SimpleGrantedAuthority(role.name()));
    }

    // Хеш пароля из БД: нужен Spring Security для проверки при логине.
    @Override
    public String getPassword() {
        return password;
    }

    // Логин пользователя: он же subject в JWT и ключ поиска в БД.
    @Override
    public String getUsername() {
        return name;
    }

    // Срок действия аккаунта не проверяем: его контролирует срок access-токена.
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    // Блокировка аккаунта не проверяется: авторизация строится только на JWT.
    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    // Пароль считается бессрочным: его актуальность проверяет сам Security.
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    // Аккаунт всегда активен: статус пользователя в JWT не выносится.
    @Override
    public boolean isEnabled() {
        return true;
    }
}
