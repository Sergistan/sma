package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * Маппер пользователей. При создании сущности из запроса роль всегда ROLE_USER
 * (администратора через API создать нельзя), коллекции связей игнорируются.
 */
@Mapper(componentModel = "spring",
        imports = {
                Role.class
        })
public interface UserMapper {

    // Сущность -> ответ (наружу уходит только id, имя и email — пароля в
    // UserResponse нет вовсе, хеш не попадает даже в память ответа).
    UserResponse toResponse(User user);

    // Запрос регистрации -> сущность; пароль кодируется отдельно в сервисе.
    // id игнорируется: пользователь не может получить id из запроса клиента.
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "role", expression = "java(Role.ROLE_USER)")
    @Mapping(target = "friends", ignore = true)
    @Mapping(target = "followers", ignore = true)
    @Mapping(target = "friendRequests", ignore = true)
    User toEntity(RegisterRequest request);

    // Список пользователей -> список ответов без паролей и хешей.
    List<UserResponse> toListResponse(List<User> users);
}
