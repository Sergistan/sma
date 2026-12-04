package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.UserDto;
import com.utochkin.kafkaproducerforsma.models.User;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Контракт сервиса пользователей: регистрация, дружба, подписки.
 */
public interface UserService {

    // Поиск пользователя по имени; бросает 404, если не найден.
    User findByName(String name);

    // Поиск пользователя по id; бросает 404, если не найден.
    User getById(Long id);

    // Регистрация нового пользователя (пароль хешируется внутри).
    User createUser(UserDto userDto);

    // Отправка заявки <добавить в друзья>: заявитель становится подписчиком.
    Long createFriendRequest(Long userIdTo);

    // Принятие заявки: оба пользователя становятся друзьями.
    Long acceptFriendRequest(Long userIdSendedRequest);

    // Отклонение заявки: отправитель остаётся подписчиком.
    Long refuseFriendRequest(Long userIdSendedRequest);

    // Отписка текущего пользователя от указанного.
    Long refuseFollower(Long userId);

    // Удаление из друзей; чат между ними удаляется.
    Long deleteFriend(Long userIdDeleted);

    // Все пользователи (только ADMIN), постранично.
    List<UserDto> getAllUsers(Pageable pageable);

    // Id пользователя по имени.
    Long getIdUser(String username);

    // Список друзей текущего пользователя.
    List<UserDto> getAllUsersFriends();

    // Список подписчиков текущего пользователя.
    List<UserDto> getAllUsersFollowers();
}
