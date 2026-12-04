package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.UserDto;
import com.utochkin.kafkaproducerforsma.events.FriendDeletedEvent;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.SecurityUtils;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;

/**
 * Сервис пользователей: регистрация, поиск, дружба, подписки.
 * Правила соцсети: заявка в друзья делает отправителя подписчиком навсегда,
 * принятие заявки делает пользователей друзьями (и взаимными подписчиками).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;
    // Публикация событий вместо прямого вызова ChatService развязывает цикл
    // UserService -> ChatService -> UserService: этот сервис ничего не знает
    // о чатах, за расчистку чата отвечает FriendDeletedEventListener.
    private final ApplicationEventPublisher eventPublisher;

    // Ищет пользователя по имени; 404, если не найден.
    @Transactional(readOnly = true)
    @Override
    public User findByName(String username) {
        return userRepository.findByName(username).orElseThrow(UserNotFoundException::new);
    }

    // Возвращает пользователя по id; 404, если не найден.
    @Transactional(readOnly = true)
    @Override
    public User getById(Long userId) {
        return userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
    }

    // Регистрация: пароль хешируется BCrypt, роль всегда ROLE_USER.
    @Override
    public User createUser(UserDto userDto) {
        User user = userMapper.toEntity(userDto);
        user.setPassword(passwordEncoder.encode(userDto.getPassword()));
        return userRepository.save(user);
    }

    // Заявка в друзья: отправитель становится подписчиком и появляется
    // в списке заявок получателя. Повторная заявка другу — ошибка 400.
    @Override
    public Long sendFriendRequest(Long recipientId) {
        User requester = currentUser();
        checkNotSelfAction(requester, recipientId);

        User recipient = requireUser(recipientId);
        if (requester.getFriends().contains(recipient)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже дружит с пользователем с id = %s", requester.getId(), recipientId));
        }
        recipient.addFollower(requester);
        recipient.addFriendRequest(requester);
        return requester.getId();
    }


    // Принятие заявки: оба становятся друзьями и подписчиками друг на друга.
    @Override
    public Long acceptFriendRequest(Long requesterId) {
        User accepter = currentUser();
        checkNotSelfAction(accepter, requesterId);

        User requester = requireUser(requesterId);
        removeExistingFriendRequest(accepter, requester);
        if (accepter.getFriends().contains(requester)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже дружит с пользователем с id = %s", accepter.getId(), requesterId));
        }
        accepter.addFriend(requester);
        requester.addFollower(accepter);
        return accepter.getId();
    }

    // Отклонение заявки: отправитель остаётся подписчиком (правило соцсети).
    @Override
    public Long rejectFriendRequest(Long requesterId) {
        User rejecter = currentUser();
        checkNotSelfAction(rejecter, requesterId);

        User requester = requireUser(requesterId);
        removeExistingFriendRequest(rejecter, requester);

        if (requester.getFriends().contains(rejecter)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже принял заявку пользователя с id = %s", rejecter.getId(), requesterId));
        }
        return rejecter.getId();
    }

    // Отписка: удаляет текущего пользователя из подписчиков указанного.
    @Override
    public Long unfollowUser(Long userId) {
        User unfollower = currentUser();
        checkNotSelfAction(unfollower, userId);

        User followed = requireUser(userId);
        if (!followed.getFollowers().contains(unfollower)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s не подписан на пользователя с id = %s", unfollower.getId(), userId));
        }
        followed.deleteFollower(unfollower);
        return unfollower.getId();
    }

    // Удаление из друзей: инициатор отписывается, второй остаётся подписчиком.
    // Чат между бывшими друзьями удаляется ПОСЛЕ коммита этой транзакции —
    // слушателем FriendDeletedEventListener по событию FriendDeletedEvent.
    @Override
    public Long deleteFriend(Long friendId) {
        User initiator = currentUser();
        checkNotSelfAction(initiator, friendId);

        User friend = requireUser(friendId);
        if (!initiator.getFriends().contains(friend)) {
            throw new BadInputDataException(String.format("У пользователя с id = %s нет друга с id = %s", initiator.getId(), friendId));
        }
        initiator.deleteFriend(friend);
        friend.deleteFollower(initiator);

        if (initiator.getChats().stream()
                .anyMatch(chat -> friend.getChats().contains(chat))) {
            Chat chat = initiator.getChats().stream().filter(x -> x.getUsers().contains(friend)).findFirst().orElseThrow(ChatNotFoundException::new);
            eventPublisher.publishEvent(new FriendDeletedEvent(chat.getId()));
        }
        return initiator.getId();
    }

    // Все пользователи: только для администратора, постранично.
    @Transactional(readOnly = true)
    @Override
    public List<UserDto> getAllUsers(Pageable pageable) {
        checkAdminAccess();
        return userMapper.toListDto(userRepository.findAll(pageable).getContent());
    }

    // Ищет id пользователя по имени.
    @Transactional(readOnly = true)
    @Override
    public Long getUserIdByUsername(String username) {
        return findByName(username).getId();
    }

    // Список друзей текущего пользователя.
    @Transactional(readOnly = true)
    @Override
    public List<UserDto> getFriendsOfCurrentUser() {
        User user = currentUser();
        if (!user.getFriends().isEmpty()) {
            return userMapper.toListDto(user.getFriends().stream().toList());
        }
        return Collections.emptyList();
    }

    // Список подписчиков текущего пользователя.
    @Transactional(readOnly = true)
    @Override
    public List<UserDto> getFollowersOfCurrentUser() {
        User user = currentUser();
        if (!user.getFollowers().isEmpty()) {
            return userMapper.toListDto(user.getFollowers().stream().toList());
        }
        return Collections.emptyList();
    }

    // Проверяет, что текущий пользователь — администратор.
    public void checkAdminAccess() throws ForbiddenException {
        String username = SecurityUtils.currentUsername();
        List<String> allNameAdmins = userRepository.getAllNameAdmins();
        if (allNameAdmins.stream().noneMatch(x -> x.equals(username))) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }

    // Текущий (аутентифицированный) пользователь; 404, если его нет в БД.
    private User currentUser() {
        return userRepository.findByName(SecurityUtils.currentUsername()).orElseThrow(UserNotFoundException::new);
    }

    // Пользователь по id; 404, если не найден.
    private User requireUser(Long userId) {
        return userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
    }

    // Нельзя отправить заявку/дружить/отписаться от самого себя.
    private void checkNotSelfAction(User user, Long targetUserId) {
        if (user.getId().equals(targetUserId)) {
            throw new BadInputDataException("Нельзя отправить заявку самому себе");
        }
    }

    // Заявка должна существовать, иначе принимать/отклонять нечего:
    // удаляет её и бросает 400, если заявки не было.
    private void removeExistingFriendRequest(User recipient, User requester) {
        if (recipient.getFriendRequests().contains(requester)) {
            recipient.deleteFriendRequest(requester);
        } else
            throw new BadInputDataException(String.format("Нет заявки в друзья от пользователя %s", requester.getName()));
    }
}
