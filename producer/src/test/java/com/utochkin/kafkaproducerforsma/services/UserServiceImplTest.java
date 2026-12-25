package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.events.FriendDeletedEvent;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.common.entity.Role;
import com.utochkin.common.entity.User;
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
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;


/**
 * Правила дружбы и подписок: заявки, их принятие и отклонение, отписка
 * и удаление друга.
 * <p>
 * Гарантия класса: операции над парой пользователей выполняются атомарно
 * (строки пары блокируются), а побочные эффекты — разрыв дружбы, отмена
 * заявки, удаление общего чата — происходят только там, где это предусмотрено
 * правилами, и не оставляют «полуразорванных» пар.
 */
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
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private PasswordEncoder passwordEncoder;

    // Поиск по имени возвращает сущность из БД без преобразований:
    // клиент получает именно того пользователя, которого нашли по имени.
    @Test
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

    // Неизвестное имя -> UserNotFoundException: контроллер превращает это в 404,
    // а не в пустой ответ или 500.
    @Test
    void notFindByName() {
        doThrow(UserNotFoundException.class).when(userRepository).findByName(Mockito.anyString());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.findByName(Mockito.anyString()));
    }

    // Поиск по id возвращает сущность из БД: автора поста или сообщения можно
    // отдать клиенту без дополнительных запросов.
    @Test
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

    // Неизвестный id -> UserNotFoundException: клиент получает 404, а не 500.
    @Test
    void notFindById() {
        doThrow(UserNotFoundException.class).when(userRepository).findById(Mockito.anyLong());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.getById(Mockito.anyLong()));
    }

    // Заявка в друзья: автор становится подписчиком получателя, а у получателя
    // появляется заявка — подписка и заявка создаются одной операцией.
    @Test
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

    // Заявка самому себе -> BadInputDataException: иначе пользователь
    // подписался бы на самого себя.
    @Test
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

    // Заявка существующему другу -> BadInputDataException: дружба уже есть,
    // повторная заявка только плодит лишние строки.
    @Test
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

    // Повторная заявка, ожидающая решения, -> BadInputDataException:
    // пользователь не должен копить одинаковые заявки.
    @Test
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

    // Принятие заявки делает пару друзьями: дружба и взаимная подписка
    // закрепляются симметрично, а сама заявка снимается.
    @Test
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

    // Взаимные заявки: принятие одной удаляет встречную — пользователи уже
    // друзья, заявке негде висеть.
    @Test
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

    // Принятие своей же заявки -> BadInputDataException: принимать нечего.
    @Test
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
        Assertions.assertThrows(BadInputDataException.class, () -> userService.acceptFriendRequest(user2.getId()));
    }

    // Принятие заявки от того, с кем уже друзья -> BadInputDataException.
    // Проверка «уже друзья» стоит ДО снятия заявки, поэтому ни заявка,
    // ни дружба, ни подписки не меняются.
    @Test
    void acceptFriendRequestAlreadyFriend() {
        User requester = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User accepter = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        // Принимающий уже дружит с запрашивающим — принять заявку нельзя.
        accepter.addFriend(requester);
        // Заявка запрашивающего при этом ещё висит: без неё принятие
        // отвалилось бы на «нет заявки» (BadInputDataException с другим
        // текстом), и проверка «уже друзья» не была бы проверена вовсе.
        accepter.addFriendRequest(requester);

        when(currentUserProvider.currentUser()).thenReturn(accepter);
        // Строки обоих пользователей блокируются lockUserPair'ом.
        when(userRepository.findByIdForUpdate(requester.getId())).thenReturn(Optional.of(requester));
        when(userRepository.findByIdForUpdate(accepter.getId())).thenReturn(Optional.of(accepter));

        BadInputDataException exception = Assertions.assertThrows(BadInputDataException.class,
                () -> userService.acceptFriendRequest(requester.getId()));

        // Именно правило «уже друзья», а не «нет заявки».
        Assertions.assertTrue(exception.getMessage().contains("уже дружит"),
                "Ожидалась ошибка «уже дружит», получено: " + exception.getMessage());

        // Состояние пары не изменилось: дружба на месте, заявка не снята,
        // взаимной подписки не появилось.
        Assertions.assertTrue(accepter.getFriends().contains(requester));
        Assertions.assertTrue(accepter.getFriendRequests().contains(requester));
        Assertions.assertFalse(requester.getFollowers().contains(accepter));
    }

    // Принятие несуществующей заявки -> BadInputDataException: принять нечего,
    // а дружба не должна появляться «из воздуха».
    @Test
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

    // Отклонение несуществующей заявки -> BadInputDataException: клиент получает
    // внятный отказ, а не «успех» вхолостую.
    @Test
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

    // Отклонение заявки снимает саму заявку, но оставляет заявителя подписчиком:
    // правило соцсети — отказ в дружбе не отменяет подписку.
    @Test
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

    // Отклонение своей заявки -> BadInputDataException: заявку можно отклонить
    // только другому человеку.
    @Test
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

    // Отклонение заявки от того, с кем уже друзья -> BadInputDataException:
    // состояние пары и так корректно, лишние изменения ему не нужны.
    @Test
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

    // Отписка разрывает дружбу в обе стороны: остаются только односторонние
    // подписки, состояния «друзья без подписки» в модели не остаётся.
    @Test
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

    // Отписка отменяет и висящую заявку в друзья: иначе её можно было бы принять
    // позже и «восстановить» отказ от дружбы.
    @Test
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

        // Пользователь user1 отправил заявку user2: он и подписчик, и висящая заявка.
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

    // Отписка самого себя -> BadInputDataException: пользователь не может быть
    // своим же подписчиком.
    @Test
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

    // Отписка от того, на кого не подписан, -> BadInputDataException: подписка
    // должна существовать, чтобы её отменить.
    @Test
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

    // Отписка от друга с общим чатом: дружба разорвана, а чат пары удалится
    // слушателем события FriendDeletedEvent.
    @Test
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

    // Оба способа разорвать связь — удаление друга и отписка — оставляют
    // ОДНО и то же состояние подписок: инициатор перестаёт подписываться на
    // другого, а второй остаётся подписчиком инициатора. Правило одно для
    // обоих действий, иначе «друг удалён» и «отписался» расходились бы.
    @Test
    void deleteFriendAndUnfollowLeaveSameSubscriptionState() {
        // Пара друзей с взаимными подписками.
        User[] pair = friendsWithMutualFollowers();

        when(currentUserProvider.currentUser()).thenReturn(pair[0]);
        when(userRepository.findByIdForUpdate(pair[0].getId())).thenReturn(Optional.of(pair[0]));
        when(userRepository.findByIdForUpdate(pair[1].getId())).thenReturn(Optional.of(pair[1]));
        when(chatRepository.findCommonChat(pair[0].getId(), pair[1].getId())).thenReturn(Optional.empty());

        userService.deleteFriend(pair[1].getId());

        Assertions.assertFalse(pair[0].getFriends().contains(pair[1]), "Дружба должна быть разорвана");
        Assertions.assertFalse(pair[1].getFollowers().contains(pair[0]),
                "Инициатор больше не подписан на другого");
        Assertions.assertTrue(pair[0].getFollowers().contains(pair[1]),
                "Второй остаётся подписчиком инициатора");

        // Та же операция через отписку: состояние подписок должно совпасть.
        User[] pair2 = friendsWithMutualFollowers();

        when(currentUserProvider.currentUser()).thenReturn(pair2[0]);
        when(userRepository.findByIdForUpdate(pair2[0].getId())).thenReturn(Optional.of(pair2[0]));
        when(userRepository.findByIdForUpdate(pair2[1].getId())).thenReturn(Optional.of(pair2[1]));
        when(chatRepository.findCommonChat(pair2[0].getId(), pair2[1].getId())).thenReturn(Optional.empty());

        userService.unfollowUser(pair2[1].getId());

        Assertions.assertFalse(pair2[0].getFriends().contains(pair2[1]), "Дружба должна быть разорвана");
        Assertions.assertFalse(pair2[1].getFollowers().contains(pair2[0]),
                "Инициатор больше не подписан на другого");
        Assertions.assertTrue(pair2[0].getFollowers().contains(pair2[1]),
                "Второй остаётся подписчиком инициатора");
    }

    // Пара друзей с взаимными подписками: fresh-объекты, чтобы состояния
    // двух операций не влияли друг на друга.
    private User[] friendsWithMutualFollowers() {
        User initiator = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        User other = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .followers(new HashSet<>())
                .friendRequests(new HashSet<>())
                .build();

        initiator.addFriend(other);
        other.addFriend(initiator);
        initiator.addFollower(other);
        other.addFollower(initiator);
        return new User[]{initiator, other};
    }

    // Удаление друга удаляет их общий чат: публикуется FriendDeletedEvent,
    // и слушатель убирает чат уже после коммита транзакции.
    @Test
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

    // Удаление друга без общего чата: событие не публикуется — удалять нечего.
    @Test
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

    // Удаление того, с кем дружбы нет, -> BadInputDataException: разрыв дружбы
    // не должен выглядеть как успешная операция.
    @Test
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

    // Удаление себя из друзей -> BadInputDataException: себя из своей же дружбы
    // удалить нельзя.
    @Test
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

    // Список всех пользователей доступен только администратору: проверка прав
    // идёт до выборки из БД, поэтому посторонний список не утекает.
    @Test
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

    // Не-администратор -> ForbiddenException: список всех пользователей
    // наружу не отдаётся.
    @Test
    void getAllUsersAccessDenied() {
        // Проверка прав отклоняет не-администратора.
        doThrow(ForbiddenException.class).when(adminAccessChecker).checkAdminAccess();

        Assertions.assertThrows(ForbiddenException.class, () -> userService.getAllUsers(PageRequest.of(0, 10)));
    }

    // Пользователей нет -> пустой список, а не ошибка: клиент получает
    // корректный пустой JSON-массив.
    @Test
    void getAllUsersWhenNoUsers() {
        when(userRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(Collections.emptyList()));
        when(userMapper.toListResponse(Collections.emptyList())).thenReturn(Collections.emptyList());

        Assertions.assertEquals(Collections.emptyList(), userService.getAllUsers(PageRequest.of(0, 10)));
    }

    // Id пользователя по имени: без него нельзя построить запросы дружбы
    // и подписок.
    @Test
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

    // Неизвестное имя -> UserNotFoundException: клиент получает 404 вместо
    // молчаливого null.
    @Test
    void notGetIdUser() {
        doThrow(UserNotFoundException.class).when(userRepository).findByName(Mockito.anyString());
        Assertions.assertThrows(UserNotFoundException.class, () -> userService.getUserIdByUsername(Mockito.anyString()));
    }

    // Список друзей текущего пользователя: страница друзей отдаётся в DTO
    // и постранично, а не одним тяжёлым списком.
    @Test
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

    // Друзей нет -> пустой список, а не ошибка: экран друзей должен открываться
    // пустым.
    @Test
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

    // Список подписчиков текущего пользователя: подписки отдаются постранично
    // и в DTO, как и список друзей.
    @Test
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

    // Подписчиков нет -> пустой список, а не ошибка: экран подписчиков должен
    // открываться пустым.
    @Test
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
