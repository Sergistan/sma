package com.utochkin.kafkaproducerforsma.security;


import com.utochkin.kafkaproducerforsma.models.User;

/** Фабрика JwtEntity: сущность пользователя -> UserDetails для Security. */
public class JwtEntityFactory {

    public static JwtEntity create(final User user) {
        return new JwtEntity(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPassword(),
                user.getRole()
        );
    }

}
