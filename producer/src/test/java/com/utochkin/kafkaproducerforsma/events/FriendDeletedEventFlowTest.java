package com.utochkin.kafkaproducerforsma.events;

import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.UserDto;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Интеграционный тест развязки цикла User -> Chat: удаление друга публикует
 * FriendDeletedEvent, а слушатель FriendDeletedEventListener удаляет общий чат
 * ПОСЛЕ коммита в НОВОЙ транзакции (REQUIRES_NEW). Проверяется на настоящей
 * БД и настоящих сервисах — юнит-тесты такой сценарий (потерю DELETE в уже
 * закоммиченной транзакции) поймать не могут.
 */
public class FriendDeletedEventFlowTest extends BaseSpringTestFull {

    // Уникальные имена, чтобы тест не конфликтовал с liquibase-сидами
    // и другими интеграционными тестами, использующими ту же БД.
    private static final String NAME_1 = "EventSergey";
    private static final String NAME_2 = "EventIlya";

    @Autowired
    private UserService userService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private ChatRepository chatRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    // Полный сценарий: заявка в друзья -> принятие -> чат -> удаление друга.
    // После deleteFriend чат должен исчезнуть: событие публикуется внутри
    // транзакции удаления, а слушатель срабатывает после её коммита.
    @Test
    void deleteFriendRemovesSharedChatAfterCommit() {
        Long id1 = userService.createUser(userDto(NAME_1)).getId();
        Long id2 = userService.createUser(userDto(NAME_2)).getId();

        // Ilya отправляет заявку Sergey.
        authenticateAs(NAME_2);
        userService.createFriendRequest(id1);

        // Sergey принимает заявку — теперь они друзья.
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        // Sergey создаёт чат между собой и Ilya.
        ChatDto chatDto = new ChatDto();
        chatDto.setFirstUserId(id1);
        chatDto.setSecondUserId(id2);
        Long chatId = chatService.createChat(chatDto).getId();
        Assertions.assertTrue(chatRepository.existsById(chatId));

        // Sergey удаляет Ilya из друзей.
        userService.deleteFriend(id2);

        // Чат удалён слушателем в отдельной (REQUIRES_NEW) транзакции.
        Assertions.assertFalse(chatRepository.existsById(chatId));
    }

    // Удаление друга без общего чата не должно ничего ломать.
    @Test
    void deleteFriendWithoutChatDoesNothingToChats() {
        Long id1 = userService.createUser(userDto(NAME_1)).getId();
        Long id2 = userService.createUser(userDto(NAME_2)).getId();

        authenticateAs(NAME_2);
        userService.createFriendRequest(id1);
        authenticateAs(NAME_1);
        userService.acceptFriendRequest(id2);

        long chatsBefore = chatRepository.count();

        userService.deleteFriend(id2);

        Assertions.assertEquals(chatsBefore, chatRepository.count());
    }

    // Чистим за собой: сначала связующие таблицы (FK не дают удалить
    // пользователей раньше), затем самих пользователей. Чат в успешном
    // сценарии уже удалён слушателем; связки убираем на случай падения
    // теста на середине.
    @AfterEach
    void cleanUp() {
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

    // DTO регистрации для userService.createUser.
    private UserDto userDto(String name) {
        return UserDto.builder()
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
