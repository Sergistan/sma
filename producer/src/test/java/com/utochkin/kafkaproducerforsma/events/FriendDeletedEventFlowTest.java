package com.utochkin.kafkaproducerforsma.events;

import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Интеграционный тест развязки цикла User -> Chat: удаление друга публикует
 * FriendDeletedEvent, а слушатель FriendDeletedEventListener удаляет общий чат
 * ПОСЛЕ коммита в НОВОЙ транзакции (REQUIRES_NEW). Проверяется на настоящей
 * БД и настоящих сервисах — юнит-тесты такой сценарий (потерю DELETE в уже
 * закоммиченной транзакции) поймать не могут.
 *
 * Проверяются три вещи:
 * 1) чат пары удаляется именно слушателем (шпион подтверждает вызов
 *    onFriendDeleted с id чата), а не «случайно» синхронно в deleteFriend;
 * 2) вместе с чатом корректно рвётся дружба и подписка (строки friends и
 *    followers в обе стороны);
 * 3) при откате транзакции удаления чат остаётся на месте — ради этого
 *    событие и слушаются в AFTER_COMMIT.
 */
public class FriendDeletedEventFlowTest extends BaseSpringTestFull {

    // Уникальные имена, чтобы тест не конфликтовал с liquibase-сидами
    // и другими интеграционными тестами, использующими ту же БД.
    private static final String NAME_1 = "EventSergey";
    private static final String NAME_2 = "EventIlya";

    @Autowired
    private AuthService authService;
    @Autowired
    private UserService userService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private ChatRepository chatRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private EntityManager entityManager;

    // Слушатель подменён шпионом: так видно, что удаление чата идёт через
    // событие (вызов onFriendDeleted), а не «случайно» синхронно в
    // deleteFriend. Шпион вызывает настоящий метод, поэтому поведение
    // не меняется.
    @SpyBean
    private FriendDeletedEventListener friendDeletedEventListener;

    // Полный сценарий: заявка в друзья -> принятие -> чат -> удаление друга.
    // После deleteFriend чат должен исчезнуть: событие публикуется внутри
    // транзакции удаления, а слушатель срабатывает после её коммита.
    @Test
    void deleteFriendRemovesSharedChatAfterCommit() {
        Long id1 = authService.register(userDto(NAME_1)).getId();
        Long id2 = authService.register(userDto(NAME_2)).getId();

        // Ilya отправляет заявку Sergey.
        authenticateAs(NAME_2);
        userService.sendFriendRequest(id1);

        // Sergey принимает заявку — теперь они друзья.
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        // Sergey создаёт чат между собой и Ilya.
        Long chatId = createChat(id1, id2);
        Assertions.assertTrue(chatRepository.existsById(chatId));

        // До удаления: дружба симметрична (в friends по строке на каждую
        // сторону), подписки тоже взаимны.
        Assertions.assertEquals(1, friendsCount(id1, id2));
        Assertions.assertEquals(1, friendsCount(id2, id1));
        Assertions.assertEquals(1, followersCount(id1, id2));
        Assertions.assertEquals(1, followersCount(id2, id1));

        // Sergey удаляет Ilya из друзей.
        userService.deleteFriend(id2);

        // Чат удалён слушателем в отдельной (REQUIRES_NEW) транзакции.
        Assertions.assertFalse(chatRepository.existsById(chatId));
        // Связки чата с участниками тоже удалены — чат не «осиротел».
        Assertions.assertEquals(0, chatMembersCount(chatId));

        // Удаление чата пришло именно через событие с id этого чата.
        verify(friendDeletedEventListener).onFriendDeleted(new FriendDeletedEvent(chatId));

        // Дружба разорвана в обе стороны.
        Assertions.assertEquals(0, friendsCount(id1, id2));
        Assertions.assertEquals(0, friendsCount(id2, id1));
        // Инициатор удаления отписался от друга, а второй остался его
        // подписчиком (правило «удаление из друзей: инициатор отписывается»).
        Assertions.assertEquals(0, followersCount(id2, id1));
        Assertions.assertEquals(1, followersCount(id1, id2));
    }

    // Отписка от друга: дружба рвётся, а их общий чат удаляется слушателем
    // (тот же каскад, что у deleteFriend).
    @Test
    void unfollowFriendBreaksFriendshipAndRemovesChat() {
        Long id1 = authService.register(userDto(NAME_1)).getId();
        Long id2 = authService.register(userDto(NAME_2)).getId();

        authenticateAs(NAME_2);
        userService.sendFriendRequest(id1);
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        Long chatId = createChat(id1, id2);
        Assertions.assertTrue(chatRepository.existsById(chatId));

        // Sergey отписывается от Ilya: друзьями быть больше нельзя.
        userService.unfollowUser(id2);

        Assertions.assertFalse(chatRepository.existsById(chatId));
        Assertions.assertEquals(0, chatMembersCount(chatId));
        verify(friendDeletedEventListener).onFriendDeleted(new FriendDeletedEvent(chatId));

        // Дружба разорвана в обе стороны.
        Assertions.assertEquals(0, friendsCount(id1, id2));
        Assertions.assertEquals(0, friendsCount(id2, id1));
        // Отписка — это подписка: Sergey больше не подписчик Ilya...
        Assertions.assertEquals(0, followersCount(id2, id1));
        // ...а Ilya остаётся подписчиком Sergey.
        Assertions.assertEquals(1, followersCount(id1, id2));
    }

    // Удаление друга без общего чата не должно ничего ломать: событие
    // не публикуется (нет чата — нечего удалять).
    @Test
    void deleteFriendWithoutChatDoesNothingToChats() {
        Long id1 = authService.register(userDto(NAME_1)).getId();
        Long id2 = authService.register(userDto(NAME_2)).getId();

        authenticateAs(NAME_2);
        userService.sendFriendRequest(id1);
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        long chatsBefore = chatRepository.count();

        userService.deleteFriend(id2);

        Assertions.assertEquals(chatsBefore, chatRepository.count());
        // События не было — слушатель не вызывался.
        verify(friendDeletedEventListener, never()).onFriendDeleted(any());
    }

    // Откат транзакции удаления друга: чат остаётся на месте, потому что
    // слушатель срабатывает только после успешного коммита (AFTER_COMMIT).
    // Это и есть смысл такой схемы: неудачное удаление друга не должно
    // уничтожить переписку пары.
    @Test
    void rollbackOfDeleteFriendKeepsChatAndFriendship() {
        Long id1 = authService.register(userDto(NAME_1)).getId();
        Long id2 = authService.register(userDto(NAME_2)).getId();

        authenticateAs(NAME_2);
        userService.sendFriendRequest(id1);
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        Long chatId = createChat(id1, id2);
        Assertions.assertTrue(chatRepository.existsById(chatId));

        // deleteFriend внутри внешней транзакции: после публикации события
        // транзакция откатывается исключением.
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        Assertions.assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            userService.deleteFriend(id2);
            // Сбрасываем изменения в БД: пока JPA не сделала flush, строки
            // friends ещё лежат в базе как есть.
            entityManager.flush();
            // Внутри транзакции изменения уже видны: дружба разорвана, чат
            // ещё на месте (удалять его будет слушатель — но он AFTER_COMMIT).
            Assertions.assertEquals(0, friendsCount(id1, id2));
            Assertions.assertTrue(chatRepository.existsById(chatId));
            throw new IllegalStateException("Откат транзакции удаления друга");
        }));

        // Чат на месте: событие AFTER_COMMIT при откате не выполняется.
        Assertions.assertTrue(chatRepository.existsById(chatId));
        Assertions.assertEquals(2, chatMembersCount(chatId));
        verify(friendDeletedEventListener, never()).onFriendDeleted(any());

        // Дружба и подписки тоже на месте: транзакция откатилась целиком.
        Assertions.assertEquals(1, friendsCount(id1, id2));
        Assertions.assertEquals(1, friendsCount(id2, id1));
        Assertions.assertEquals(1, followersCount(id1, id2));
        Assertions.assertEquals(1, followersCount(id2, id1));
    }

    // Чистим за собой: сначала чаты (вместе со связями), затем связующие
    // таблицы (FK не дают удалить пользователей раньше), затем самих
    // пользователей. Чат в успешном сценарии уже удалён слушателем, но при
    // откате или падении теста он остаётся — иначе следующий прогон нашёл бы
    // его через findCommonChat и createChat отказал бы создавать чат.
    @AfterEach
    void cleanUp() {
        List<Long> chatIds = jdbcTemplate.queryForList(
                "select chats_id from users_chats where user_id in (select id from users where name in (?, ?))",
                Long.class, NAME_1, NAME_2);
        if (!chatIds.isEmpty()) {
            // Удаление через репозиторий: Hibernate убирает и связи
            // users_chats, а на сырой SQL удаление чата упало бы на FK.
            chatRepository.deleteAllById(chatIds);
        }
        jdbcTemplate.update(
                "delete from users_chats where user_id in (select id from users where name in (?, ?))",
                NAME_1, NAME_2);
        jdbcTemplate.update(
                "delete from friends where user_id in (select id from users where name in (?, ?)) or friend_id in (select id from users where name in (?, ?))",
                NAME_1, NAME_2, NAME_1, NAME_2);
        jdbcTemplate.update(
                "delete from followers where user_id in (select id from users where name in (?, ?)) or follower_id in (select id from users where name in (?, ?))",
                NAME_1, NAME_2, NAME_1, NAME_2);
        jdbcTemplate.update(
                "delete from friend_requests where user_id in (select id from users where name in (?, ?)) or friend_request_id in (select id from users where name in (?, ?))",
                NAME_1, NAME_2, NAME_1, NAME_2);
        jdbcTemplate.update("delete from users where name in (?, ?)", NAME_1, NAME_2);
        SecurityContextHolder.clearContext();
    }

    // Создаёт чат между парой пользователей и возвращает его id.
    private Long createChat(Long id1, Long id2) {
        CreateChatRequest chatDto = new CreateChatRequest();
        chatDto.setFirstUserId(id1);
        chatDto.setSecondUserId(id2);
        return chatService.createChat(chatDto).getId();
    }

    // Строки friends симметричны: у друзей есть строка (u1,u2) и (u2,u1).
    private int friendsCount(Long userId, Long friendId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from friends where user_id = ? and friend_id = ?", Integer.class, userId, friendId);
    }

    // Строка followers (user_id, follower_id): у user_id есть подписчик
    // follower_id. Подписка односторонняя, поэтому направление важно.
    private int followersCount(Long userId, Long followerId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from followers where user_id = ? and follower_id = ?", Integer.class, userId, followerId);
    }

    // Сколько участников (строк users_chats) у чата.
    private int chatMembersCount(Long chatId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from users_chats where chats_id = ?", Integer.class, chatId);
    }

    // DTO регистрации для authService.register.
    private RegisterRequest userDto(String name) {
        return RegisterRequest.builder()
                .name(name)
                .password("111")
                .email(name.toLowerCase() + "@example.com")
                .build();
    }

    // Подменяет текущего пользователя в SecurityContext (как делает JwtTokenFilter).
    private void authenticateAs(String name) {
        Authentication authentication = Mockito.mock(Authentication.class);
        Mockito.doReturn(name).when(authentication).getName();
        org.springframework.security.core.context.SecurityContext context =
                SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
