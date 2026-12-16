package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.events.FriendDeletedEvent;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.services.impl.UserServiceImpl;
import com.utochkin.kafkaproducerforsma.utils.ChatFixtures;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;


@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @InjectMocks
    private UserServiceImpl userService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ChatRepository chatRepository;
    @Mock
    private UserMapper userMapper;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    // Поиск пользователя по имени.
    void findByName() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        doReturn(Optional.of(user1)).when(userRepository).findByName(user1.getName());
        Assertions.assertEquals(user1, userService.findByName(user1.getName()));
    }

    @Test
    // Неизвестное имя -> UserNotFound.
    void notFindByName() {
        doThrow(UserNotFoundException.class).when(userRepository).findByName(Mockito.anyString());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.findByName(Mockito.anyString()));
    }

    @Test
    // Поиск пользователя по id.
    void getById() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Mockito.doReturn(Optional.of(user1)).when(userRepository).findById(user1.getId());
        Assertions.assertEquals(user1, userService.getById(user1.getId()));
    }

    @Test
    // Неизвестный id -> UserNotFound.
    void notFindById() {
        doThrow(UserNotFoundException.class).when(userRepository).findById(Mockito.anyLong());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.getById(Mockito.anyLong()));
    }

    @Test
    // Отправка заявки в друзья: автор становится подписчиком.
    void sendFriendRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);

        // Строки обоих пользователей блокируются lockUserPair'ом.
        doReturn(Optional.of(user1)).when(userRepository).findByIdForUpdate(user1.getId());
        doReturn(Optional.of(user2)).when(userRepository).findByIdForUpdate(user2.getId());

        Assertions.assertFalse(user1.getFriends().contains(user2));

        Assertions.assertEquals(user1.getId(), userService.sendFriendRequest(user2.getId()));

        Assertions.assertTrue(user2.getFollowers().contains(user1));
        Assertions.assertTrue(user2.getFriendRequests().contains(user1));
    }

    @Test
    // Заявка самому себе -> BadInputData.
    void sendFriendRequestYourself() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);

        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user1.getId()));
    }

    @Test
    // Заявка существующему другу -> BadInputData.
    void sendFriendRequestWhenAlreadyFriend() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);

        // Строки обоих пользователей блокируются lockUserPair'ом.
        doReturn(Optional.of(user1)).when(userRepository).findByIdForUpdate(user1.getId());
        doReturn(Optional.of(user2)).when(userRepository).findByIdForUpdate(user2.getId());

        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user2.getId()));
    }

    @Test
    // Заявка уже отправлена и ждёт решения -> BadInputData.
    void sendFriendRequestDuplicate() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        // Заявка user1 уже висит в списке заявок user2.
        user2.addFriendRequest(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        doReturn(Optional.of(user1)).when(userRepository).findByIdForUpdate(user1.getId());
        doReturn(Optional.of(user2)).when(userRepository).findByIdForUpdate(user2.getId());

        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user2.getId()));
    }

    @Test
    // Принятие заявки: оба становятся друзьями.
    void acceptFriendRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user2.addFollower(user1);
        user2.addFriendRequest(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user2.getFriendRequests().contains(user1));

        Assertions.assertFalse(user1.getFriends().contains(user2));

        Assertions.assertEquals(user2.getId(), userService.acceptFriendRequest(user1.getId()));
        Assertions.assertTrue(user1.getFriends().contains(user2));
        Assertions.assertTrue(user2.getFriends().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
    }

    @Test
    // Взаимные заявки: принятие одной удаляет встречную.
    void acceptFriendRequestRemovesReverseRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        // Взаимные заявки: user1 -> user2 и встречная user2 -> user1.
        user2.addFriendRequest(user1);
        user1.addFriendRequest(user2);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertEquals(user2.getId(), userService.acceptFriendRequest(user1.getId()));

        // Встречная заявка не должна оставаться висеть у уже друзей.
        Assertions.assertFalse(user1.getFriendRequests().contains(user2));
        Assertions.assertFalse(user2.getFriendRequests().contains(user1));
    }

    @Test
    // Принятие своей заявки -> BadInputData.
    void acceptFriendRequestYourself() {
        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user2);
        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user2.getId()));
    }

    @Test
    // Уже друзья -> BadInputData.
    void acceptFriendRequestAlreadyFriend() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user1.getId()));
    }

    @Test
    // Принятие несуществующей заявки -> BadInputData («принимать нечего»).
    void acceptFriendRequestWhenNoRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user2);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.acceptFriendRequest(user1.getId()));
        // Дружба не завязалась.
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
    }

    @Test
    // Отклонение несуществующей заявки -> BadInputData.
    void rejectFriendRequestWhenNoRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user2);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.rejectFriendRequest(user1.getId()));
    }

    @Test
    // Отклонение заявки: заявитель остаётся подписчиком.
    void rejectFriendRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user2.addFollower(user1);
        user2.addFriendRequest(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user2.getFriendRequests().contains(user1));

        Assertions.assertFalse(user1.getFriends().contains(user2));

        Assertions.assertEquals(user2.getId(), userService.rejectFriendRequest(user1.getId()));
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
        Assertions.assertFalse(user1.getFollowers().contains(user2));
        Assertions.assertTrue(user2.getFollowers().contains(user1));
    }

    @Test
    // Отклонение своей заявки -> BadInputData.
    void rejectFriendRequestYourself() {
        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user2);
        Assertions.assertThrows(BadInputDataException.class, () -> userService.rejectFriendRequest(user2.getId()));
    }

    @Test
    // Уже друзья -> BadInputData.
    void rejectFriendRequestAlreadyFriend() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.rejectFriendRequest(user1.getId()));
    }

    @Test
    // Отписка подписчика.
    void unfollowUser() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));
        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.empty());

        Assertions.assertTrue(user1.getFollowers().contains(user2));

        Assertions.assertEquals(user1.getId(), userService.unfollowUser(user2.getId()));
        // Отписка от друга разорвала дружбу в обе стороны.
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
        // Второй остаётся подписчиком инициатора (как в deleteFriend).
        Assertions.assertTrue(user1.getFollowers().contains(user2));
        Assertions.assertFalse(user2.getFollowers().contains(user1));
        // Общего чата нет — событие не публикуется.
        verify(eventPublisher, never()).publishEvent(any(FriendDeletedEvent.class));
    }

    @Test
    // Отписка отменяет и висящую заявку в друзья.
    void unfollowUserCancelsPendingRequest() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        // user1 отправил заявку user2: он и подписчик, и висящая заявка.
        user2.addFollower(user1);
        user2.addFriendRequest(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertEquals(user1.getId(), userService.unfollowUser(user2.getId()));

        // Подписка и заявка исчезли вместе: принять заявку больше нельзя.
        Assertions.assertFalse(user2.getFollowers().contains(user1));
        Assertions.assertFalse(user2.getFriendRequests().contains(user1));
    }

    @Test
    // Отписка самого себя -> BadInputData.
    void unfollowUserYourself() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        Assertions.assertThrows(BadInputDataException.class, () -> userService.unfollowUser(user1.getId()));
    }

    @Test
    // Нет такого подписчика -> BadInputData.
    void unfollowUserDonNotHaveFollower() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFollower(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.unfollowUser(user2.getId()));
    }

    @Test
    // Отписка от друга с общим чатом: дружба разорвана, чат удалится слушателем.
    void unfollowFriendDeletesChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));
        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.of(chat));

        Assertions.assertEquals(user1.getId(), userService.unfollowUser(user2.getId()));

        // Каскад как у deleteFriend: событие опубликовано, слушатель удалит чат.
        verify(eventPublisher).publishEvent(new FriendDeletedEvent(chat.getId()));
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
        Assertions.assertFalse(user2.getFollowers().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
    }

    @Test
    // Удаление друга удаляет их общий чат.
    void deleteFriendWithChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .participants(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);
        chat.addParticipant(user1);
        chat.addParticipant(user2);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user1.getFriends().contains(user2));

        // Общий чат существует — репозиторий находит его одним запросом.
        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.of(chat));

        Assertions.assertEquals(user1.getId(), userService.deleteFriend(user2.getId()));
        // Вместо прямого вызова ChatService сервис публикует событие
        // FriendDeletedEvent — слушатель удалит чат после коммита.
        verify(eventPublisher).publishEvent(new FriendDeletedEvent(chat.getId()));
        Assertions.assertFalse(user2.getFollowers().contains(user1));
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
    }

    @Test
    // Удаление друга без общего чата.
    void deleteFriendWithoutChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user1.getFriends().contains(user2));

        // Общего чата нет — репозиторий возвращает пустой Optional.
        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.empty());

        Assertions.assertEquals(user1.getId(), userService.deleteFriend(user2.getId()));
        verify(eventPublisher, never()).publishEvent(any(FriendDeletedEvent.class));
        Assertions.assertFalse(user2.getFollowers().contains(user1));
        Assertions.assertFalse(user1.getFriends().contains(user2));
        Assertions.assertFalse(user2.getFriends().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
    }

    @Test
    // Не является другом -> BadInputData.
    void deleteFriendDonNotHaveFriend() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.deleteFriend(user2.getId()));
    }

    @Test
    // Удаление себя из друзей -> BadInputData.
    void deleteFriendYourself() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        Assertions.assertThrows(BadInputDataException.class, () -> userService.deleteFriend(user1.getId()));
    }

    @Test
    // Все пользователи (только ADMIN).
    void getAllUsers() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        UserResponse userDto1 = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        // Мок проверки прав по умолчанию пропускает администратора.
        when(userRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(user1)));
        when(userMapper.toListResponse(List.of(user1))).thenReturn(List.of(userDto1));

        Assertions.assertEquals(List.of(userDto1), userService.getAllUsers(PageRequest.of(0, 10)));
    }

    @Test
    // Не-админ -> Forbidden.
    void getAllUsersAccessDenied() {
        // Проверка прав отклоняет не-администратора.
        doThrow(ForbiddenException.class).when(adminAccessChecker).checkAdminAccess();

        Assertions.assertThrows(ForbiddenException.class, () -> userService.getAllUsers(PageRequest.of(0, 10)));
    }

    @Test
    // Пользователей нет -> пустой список.
    void getAllUsersWhenNoUsers() {
        when(userRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(Collections.emptyList()));
        when(userMapper.toListResponse(Collections.emptyList())).thenReturn(Collections.emptyList());

        Assertions.assertEquals(Collections.emptyList(), userService.getAllUsers(PageRequest.of(0, 10)));
    }

    @Test
    // Id пользователя по имени.
    void getUserIdByUsername() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        Assertions.assertEquals(user1.getId(), userService.getUserIdByUsername(user1.getName()));
    }

    @Test
    // Неизвестное имя -> UserNotFound.
    void notGetIdUser() {
        doThrow(UserNotFoundException.class).when(userRepository).findByName(Mockito.anyString());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.getUserIdByUsername(Mockito.anyString()));
    }

    @Test
    // Список друзей.
    void getFriendsOfCurrentUser() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .password(passwordEncoder.encode("333"))
                .email("umamimi@ya.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        UserResponse userDto3 = UserResponse.builder()
                .id(3L)
                .name("Alina")
                .email("umamimi@ya.com")
                .build();

        user1.addFriend(user2);
        user1.addFriend(user3);

        when(currentUserProvider.currentUser()).thenReturn(user1);

        when(userRepository.findFriendsByUserId(user1.getId(), PageRequest.of(0, 10))).thenReturn(new PageImpl<>(List.of(user2, user3)));
        when(userMapper.toListResponse(List.of(user2, user3))).thenReturn(List.of(userDto2, userDto3));

        Assertions.assertEquals(List.of(userDto2, userDto3), userService.getFriendsOfCurrentUser(PageRequest.of(0, 10)));
    }

    @Test
    // Нет друзей -> пустой список.
    void notGetAllUsersFriends() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findFriendsByUserId(user1.getId(), PageRequest.of(0, 10))).thenReturn(new PageImpl<>(Collections.emptyList()));

        Assertions.assertEquals(Collections.emptyList(), userService.getFriendsOfCurrentUser(PageRequest.of(0, 10)));
    }

    @Test
    // Список подписчиков.
    void getFollowersOfCurrentUser() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .password(passwordEncoder.encode("333"))
                .email("umamimi@ya.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        UserResponse userDto3 = UserResponse.builder()
                .id(3L)
                .name("Alina")
                .email("umamimi@ya.com")
                .build();

        user1.addFollower(user2);
        user1.addFollower(user3);

        when(currentUserProvider.currentUser()).thenReturn(user1);

        when(userRepository.findFollowersByUserId(user1.getId(), PageRequest.of(0, 10))).thenReturn(new PageImpl<>(List.of(user2, user3)));
        when(userMapper.toListResponse(List.of(user2, user3))).thenReturn(List.of(userDto2, userDto3));

        Assertions.assertEquals(List.of(userDto2, userDto3), userService.getFollowersOfCurrentUser(PageRequest.of(0, 10)));
    }

    @Test
    // Нет подписчиков -> пустой список.
    void notGetAllUsersFollowers() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(userRepository.findFollowersByUserId(user1.getId(), PageRequest.of(0, 10))).thenReturn(new PageImpl<>(Collections.emptyList()));

        Assertions.assertEquals(Collections.emptyList(), userService.getFollowersOfCurrentUser(PageRequest.of(0, 10)));
    }
}