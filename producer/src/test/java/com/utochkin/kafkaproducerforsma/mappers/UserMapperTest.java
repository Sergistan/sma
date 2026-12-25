package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.util.Arrays;
import java.util.List;

/**
 * Юнит-тесты генерируемой MapStruct-реализации маппера пользователей.
 * Контракты: при регистрации роль всегда ROLE_USER (администратора через API
 * создать нельзя), id клиент задать не может, связи пустые, а пароль
 * копируется как есть — кодирует его сервис. Наружу (в UserResponse) уходят
 * только id, имя и email: пароля и его хеша в ответе нет вовсе.
 */
class UserMapperTest {

    private final UserMapper userMapper = Mappers.getMapper(UserMapper.class);

    // Регистрация: роль всегда ROLE_USER, id игнорируется, связи пустые,
    // пароль копируется как есть (кодирует сервис).
    @Test
    void toEntitySetsUserRoleAndIgnoresClientData() {
        RegisterRequest request = RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergey@example.com")
                .build();

        User user = userMapper.toEntity(request);

        Assertions.assertNull(user.getId());
        Assertions.assertEquals("Sergey", user.getName());
        Assertions.assertEquals("sergey@example.com", user.getEmail());
        Assertions.assertEquals("111", user.getPassword());
        Assertions.assertEquals(Role.ROLE_USER, user.getRole());
        Assertions.assertTrue(user.getFriends().isEmpty());
        Assertions.assertTrue(user.getFollowers().isEmpty());
        Assertions.assertTrue(user.getFriendRequests().isEmpty());
    }

    // Ответ: только публичные поля. Отдельно проверяем, что в DTO ответа
    // вообще нет места под пароль — иначе хеш утечёт в API.
    @Test
    void toResponseExposesOnlyPublicFields() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .email("sergey@example.com")
                .password("hash")
                .role(Role.ROLE_USER)
                .build();

        UserResponse response = userMapper.toResponse(user);

        Assertions.assertEquals(1L, response.getId());
        Assertions.assertEquals("Sergey", response.getName());
        Assertions.assertEquals("sergey@example.com", response.getEmail());
        Assertions.assertFalse(Arrays.stream(UserResponse.class.getDeclaredFields())
                .anyMatch(field -> field.getName().toLowerCase().contains("password")),
                "В UserResponse не должно быть поля с паролем");
    }

    // Список пользователей маппится в список ответов по одному в один:
    // количество и порядок сохраняются, иначе выдача потеряет записи.
    @Test
    void toListResponseMapsEveryUser() {
        User first = User.builder().id(1L).name("Sergey").email("sergey@example.com").build();
        User second = User.builder().id(2L).name("Ilya").email("ilya@example.com").build();

        List<UserResponse> responses = userMapper.toListResponse(List.of(first, second));

        Assertions.assertEquals(2, responses.size());
        Assertions.assertEquals("Sergey", responses.get(0).getName());
        Assertions.assertEquals(2L, responses.get(1).getId());
        Assertions.assertEquals("ilya@example.com", responses.get(1).getEmail());
    }
}
