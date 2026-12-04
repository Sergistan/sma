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
    User findByName(String username);

    // Поиск пользователя по id; бросает 404, если не найден.
    User getById(Long userId);

    // Регистрация нового пользователя (пароль хешируется внутри).
    User createUser(UserDto userDto);

    // Отправка заявки «добавить в друзья» получателю: заявитель становится
    // его подписчиком.
    Long sendFriendRequest(Long recipientId);

    // Принятие заявки от отправителя: оба становятся друзьями.
    Long acceptFriendRequest(Long requesterId);

    // Отклонение заявки от отправителя: отправитель остаётся подписчиком.
    Long rejectFriendRequest(Long requesterId);

    // Отписка текущего пользователя от указанного.
    Long unfollowUser(Long userId);

    // Удаление из друзей; чат между ними удаляется.
    Long deleteFriend(Long friendId);

    // Все пользователи (только ADMIN), постранично.
    List<UserDto> getAllUsers(Pageable pageable);

    // Id пользователя по имени.
    Long getUserIdByUsername(String username);

    // Список друзей текущего пользователя.
    List<UserDto> getFriendsOfCurrentUser();

    // Список подписчиков текущего пользователя.
    List<UserDto> getFollowersOfCurrentUser();
}
