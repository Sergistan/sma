package com.utochkin.kafkaproducerforsma.security;


import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Мост между Spring Security и пользователями приложения: по имени из JWT
 * загружает UserDetails для построения Authentication.
 */
@Service
@RequiredArgsConstructor
public class JwtUserDetailsService implements UserDetailsService {

    private final UserService userService;

    // Конвертирует пользователя БД в JwtEntity (UserDetails для Security).
    @Override
    public UserDetails loadUserByUsername(final String name) {
        try {
            User user = userService.findByName(name);
            return JwtEntity.from(user);
        } catch (UserNotFoundException e) {
            // Доменное «пользователь не найден» (404 в REST) переводится в
            // исключение Spring Security: из него DaoAuthenticationProvider
            // делает BadCredentialsException, и логин с несуществующим
            // именем отвечает 400, а не 500.
            throw new UsernameNotFoundException(e.getMessage());
        }
    }

}
