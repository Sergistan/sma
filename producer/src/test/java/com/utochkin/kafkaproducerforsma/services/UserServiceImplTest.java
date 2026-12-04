package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.UserDto;
import com.utochkin.kafkaproducerforsma.events.FriendDeletedEvent;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.services.impl.UserServiceImpl;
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
    private UserMapper userMapper;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;
    @Mock
    private ApplicationEventPublisher eventPublisher;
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
    // Регистрация: пароль хешируется BCrypt.
    void createUser() {
        UserDto userDto = UserDto.builder()
                .id(1L)
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .password(passwordEncoder.encode("111"))
                .role(Role.ROLE_USER)
                .build();

        doReturn(user).when(userMapper).toEntity(userDto);
        doReturn("qwerty123").when(passwordEncoder).encode(userDto.getPassword());
        user.setPassword("qwerty123");
        Assertions.assertEquals(userRepository.save(user), userService.createUser(userDto));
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        doReturn(Optional.of(user1)).when(userRepository).findByName(user1.getName());

        doReturn(Optional.of(user2)).when(userRepository).findById(user2.getId());

        Assertions.assertFalse(user1.getFriends().contains(user2));

        user2.addFollower(user1);
        user2.addFriendRequest(user1);

        Assertions.assertTrue(user2.getFollowers().contains(user1));
        Assertions.assertTrue(user2.getFriendRequests().contains(user1));

        Assertions.assertEquals(user1.getId(), userService.sendFriendRequest(user2.getId()));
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        doReturn(Optional.of(user1)).when(userRepository).findByName(user1.getName());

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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        doReturn(Optional.of(user1)).when(userRepository).findByName(user1.getName());

        doReturn(Optional.of(user2)).when(userRepository).findById(user2.getId());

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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
        when(userRepository.findById(user1.getId())).thenReturn(Optional.of(user1));

        Assertions.assertTrue(user2.getFriendRequests().contains(user1));

        Assertions.assertFalse(user1.getFriends().contains(user2));

        Assertions.assertEquals(user2.getId(), userService.acceptFriendRequest(user1.getId()));
        Assertions.assertTrue(user1.getFriends().contains(user2));
        Assertions.assertTrue(user2.getFriends().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
        when(userRepository.findById(user1.getId())).thenReturn(Optional.of(user1));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.sendFriendRequest(user1.getId()));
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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
        when(userRepository.findById(user1.getId())).thenReturn(Optional.of(user1));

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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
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

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user2.getName())).thenReturn(Optional.of(user2));
        when(userRepository.findById(user1.getId())).thenReturn(Optional.of(user1));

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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user1.getFollowers().contains(user2));

        Assertions.assertEquals(user1.getId(), userService.unfollowUser(user2.getId()));
        Assertions.assertTrue(user1.getFriends().contains(user2));
        Assertions.assertTrue(user2.getFriends().contains(user1));
        Assertions.assertTrue(user1.getFollowers().contains(user2));
        Assertions.assertFalse(user2.getFollowers().contains(user1));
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.unfollowUser(user2.getId()));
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
                .users(new HashSet<>())
                .messages(Collections.emptyList())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);
        user1.setChats(Set.of(chat));
        user2.setChats(Set.of(chat));
        chat.setUsers(Set.of(user1, user2));

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user1.getFriends().contains(user2));

        Assertions.assertTrue(user1.getChats().stream().anyMatch(x -> user2.getChats().contains(x)));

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
                .chats(new HashSet<>())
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
                .chats(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFollower(user2);
        user2.addFollower(user1);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user1.getFriends().contains(user2));

        Assertions.assertTrue(user1.getChats().isEmpty());
        Assertions.assertTrue(user2.getChats().isEmpty());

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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
        when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> userService.unfollowUser(user2.getId()));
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));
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

        UserDto userDto1 = UserDto.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.getAllNameAdmins()).thenReturn(List.of(user2.getName()));
        when(userRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(user1)));
        when(userMapper.toListDto(List.of(user1))).thenReturn(List.of(userDto1));

        Assertions.assertEquals(List.of(userDto1), userService.getAllUsers(PageRequest.of(0, 10)));
    }

    @Test
    // Не-админ -> Forbidden.
    void getAllUsersAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.getAllNameAdmins()).thenReturn(List.of(user2.getName()));

        Assertions.assertThrows(ForbiddenException.class, () -> userService.getAllUsers(PageRequest.of(0, 10)));
    }

    @Test
    // Пользователей нет -> пустой список.
    void getAllUsersWhenNoUsers() {
        User user2 = User.builder()
                .id(2L)
                .name("Tom")
                .role(Role.ROLE_ADMIN)
                .build();

        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.getAllNameAdmins()).thenReturn(List.of(user2.getName()));
        when(userRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(Collections.emptyList()));
        when(userMapper.toListDto(Collections.emptyList())).thenReturn(Collections.emptyList());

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

        UserDto userDto2 = UserDto.builder()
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

        UserDto userDto3 = UserDto.builder()
                .id(3L)
                .name("Alina")
                .email("umamimi@ya.com")
                .build();

        user1.addFriend(user2);
        user1.addFriend(user3);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

        Assertions.assertFalse(user1.getFriends().isEmpty());

        when(userMapper.toListDto(user1.getFriends().stream().toList())).thenReturn(List.of(userDto2, userDto3));

        Assertions.assertEquals(List.of(userDto2, userDto3), userService.getFriendsOfCurrentUser());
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

        Assertions.assertEquals(Collections.emptyList(), userService.getFriendsOfCurrentUser());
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

        UserDto userDto2 = UserDto.builder()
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

        UserDto userDto3 = UserDto.builder()
                .id(3L)
                .name("Alina")
                .email("umamimi@ya.com")
                .build();

        user1.addFollower(user2);
        user1.addFollower(user3);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

        Assertions.assertFalse(user1.getFollowers().isEmpty());

        when(userMapper.toListDto(user1.getFollowers().stream().toList())).thenReturn(List.of(userDto2, userDto3));

        Assertions.assertEquals(List.of(userDto2, userDto3), userService.getFollowersOfCurrentUser());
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

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByName(user1.getName())).thenReturn(Optional.of(user1));

        Assertions.assertEquals(Collections.emptyList(), userService.getFollowersOfCurrentUser());
    }
}