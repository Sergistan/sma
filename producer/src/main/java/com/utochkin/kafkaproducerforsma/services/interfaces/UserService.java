package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.models.User;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Контракт сервиса пользователей: поиск, дружба, подписки.
 */
public interface UserService {

    // Поиск пользователя по имени; бросает 404, если не найден.
    User findByName(String username);

    // Поиск пользователя по id; бросает 404, если не найден.
    User getById(Long userId);

    // Отправка заявки «добавить в друзья» получателю: заявитель становится
    // его подписчиком.
    Long sendFriendRequest(Long recipientId);

    // Принятие заявки от отправителя: оба становятся друзьями.
    Long acceptFriendRequest(Long requesterId);

    // Отклонение заявки: отправитель остаётся подписчиком.
    Long rejectFriendRequest(Long requesterId);

    // Отписка текущего пользователя от указанного.
    Long unfollowUser(Long userId);

    // Удаление из друзей; чат между ними удаляется.
    Long deleteFriend(Long friendId);

    // Все пользователи (только ADMIN), постранично.
    List<UserResponse> getAllUsers(Pageable pageable);

    // Идентификатор пользователя возвращается по его имени.
    Long getUserIdByUsername(String username);

    // Список друзей текущего пользователя, постранично.
    List<UserResponse> getFriendsOfCurrentUser(Pageable pageable);

    // Список подписчиков текущего пользователя, постранично.
    List<UserResponse> getFollowersOfCurrentUser(Pageable pageable);
}
