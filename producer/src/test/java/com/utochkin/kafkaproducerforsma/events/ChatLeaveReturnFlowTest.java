package com.utochkin.kafkaproducerforsma.events;

import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

/**
 * Интеграционный тест правила «один чат между двумя уникальными
 * пользователями» на настоящей БД.
 * <p>
 * Ключевая идея: выход из чата не удаляет связь пользователя с чатом, а
 * помечает её статусом LEFT. Поэтому:
 * 1) чат пары находится всегда (findCommonChat), и повторное создание чата
 *    для той же пары возвращает существующий чат, а не создаёт второй;
 * 2) вернуться в чат может только тот, кто его покинул: посторонний
 *    участник (даже друг оставшегося) в чат не попадает;
 * 3) когда чат покидают оба, чат удаляется и пара освобождается для нового
 *    чата.
 * <p>
 * Юнит-тесты сервиса проверяют те же правила по мокам; этот тест проверяет
 * их на настоящих данных — с живыми запросами, блокировками и каскадами.
 */
public class ChatLeaveReturnFlowTest extends BaseSpringTestFull {

    // Уникальные имена, чтобы тест не конфликтовал с сидами Liquibase и
    // другими интеграционными тестами, использующими ту же БД.
    private static final String NAME_1 = "FlowSergey";
    private static final String NAME_2 = "FlowIlya";
    private static final String NAME_3 = "FlowAlina";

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
    private EntityManager entityManager;

    // Выход из чата не ломает «один чат на пару»: повторное создание чата
    // для той же пары возвращает тот же чат (тот же id и та же история),
    // второй чат не создаётся.
    @Test
    void createChatAfterLeaveReturnsSameChat() {
        Long id1 = register(NAME_1);
        Long id2 = register(NAME_2);
        // Делает пользователей друзьями: заявка + принятие.
        beFriends(id1, id2);

        Long chatId = createChat(id1, id2);

        // Подменяет текущего пользователя в SecurityContext (как делает JwtTokenFilter).
        authenticateAs(NAME_1);
        chatService.leaveChat(chatId);

        // Чат жив, но доступ к переписке у вышедшего нет.
        Assertions.assertTrue(chatRepository.existsById(chatId));
        Assertions.assertEquals("LEFT", participationStatus(chatId, id1));
        Assertions.assertEquals("ACTIVE", participationStatus(chatId, id2));
        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getChatById(chatId));

        // Чат, из которого вышли, виден в списке своих чатов — иначе вернуться
        // в него невозможно (id чата негде взять).
        authenticateAs(NAME_1);
        List<MyChatResponse> myChats = chatService.getMyChats(PageRequest.of(0, 10));
        Assertions.assertEquals(1, myChats.size());
        Assertions.assertEquals(chatId, myChats.get(0).getId());
        Assertions.assertEquals(ParticipantStatus.LEFT, myChats.get(0).getStatus());

        // Повторное создание чата для той же пары: чат тот же самый.
        authenticateAs(NAME_1);
        Long returnedChatId = chatService.createChat(createChatRequest(id1, id2)).getId();

        Assertions.assertEquals(chatId, returnedChatId);
        Assertions.assertEquals(1, pairChatsCount(id1, id2));
        Assertions.assertEquals("ACTIVE", participationStatus(chatId, id1));
        // И доступ к чату вернулся.
        Assertions.assertEquals(chatId, chatService.getChatById(chatId).getId());
        // В списке своих чатов статус снова ACTIVE.
        List<MyChatResponse> chatsAfterReturn = chatService.getMyChats(PageRequest.of(0, 10));
        Assertions.assertEquals(1, chatsAfterReturn.size());
        Assertions.assertEquals(ParticipantStatus.ACTIVE, chatsAfterReturn.get(0).getStatus());
    }

    // В чат может вернуться только тот, кто его покинул: посторонний
    // участник (друг оставшегося) отклоняется.
    @Test
    void onlyLeftParticipantCanReturnToChat() {
        Long id1 = register(NAME_1);
        Long id2 = register(NAME_2);
        Long id3 = register(NAME_3);
        beFriends(id1, id2);
        beFriends(id2, id3);

        Long chatId = createChat(id1, id2);

        authenticateAs(NAME_1);
        chatService.leaveChat(chatId);

        // Третий пользователь — друг оставшегося, но в чат не входит.
        authenticateAs(NAME_3);
        Assertions.assertThrows(ForbiddenException.class, () -> chatService.joinChat(chatId));
        Assertions.assertEquals(1, pairChatsCount(id1, id2));

        // Вышедший возвращается в тот же чат.
        authenticateAs(NAME_1);
        Assertions.assertEquals(id1, chatService.joinChat(chatId));
        Assertions.assertEquals(chatId, chatService.getChatById(chatId).getId());
        Assertions.assertEquals("ACTIVE", participationStatus(chatId, id1));
        Assertions.assertEquals(1, pairChatsCount(id1, id2));
    }

    // Если чат покидают оба, чат удаляется: пара освобождается для нового
    // чата (иначе старый чат навсегда блокировал бы новый).
    @Test
    void chatDeletedWhenBothParticipantsLeft() {
        Long id1 = register(NAME_1);
        Long id2 = register(NAME_2);
        beFriends(id1, id2);

        Long chatId = createChat(id1, id2);

        authenticateAs(NAME_1);
        chatService.leaveChat(chatId);
        authenticateAs(NAME_2);
        chatService.leaveChat(chatId);

        Assertions.assertFalse(chatRepository.existsById(chatId));
        Assertions.assertEquals(0, pairChatsCount(id1, id2));

        // Пара может создать новый чат — и он будет новым (другим id).
        authenticateAs(NAME_1);
        Long newChatId = chatService.createChat(createChatRequest(id1, id2)).getId();
        Assertions.assertNotEquals(chatId, newChatId);
        Assertions.assertEquals(1, pairChatsCount(id1, id2));
    }

    // Регистрирует пользователя и возвращает его id: тестовые данные
    // заводятся через настоящий сервис.
    private Long register(String name) {
        return authService.register(RegisterRequest.builder()
                .name(name)
                .password("111")
                .email(name.toLowerCase() + "@example.com")
                .build()).getId();
    }

    // Делает пользователей друзьями: заявка + принятие.
    private void beFriends(Long firstId, Long secondId) {
        authenticateAs(nameOf(firstId));
        userService.sendFriendRequest(secondId);
        authenticateAs(nameOf(secondId));
        userService.acceptFriendRequest(firstId);
    }

    // Имя пользователя по id (в этом тесте id известны по порядку регистрации).
    private String nameOf(Long userId) {
        return jdbcTemplate.queryForObject("select name from users where id = ?", String.class, userId);
    }

    // Создаёт чат между парой от имени первого участника.
    private Long createChat(Long id1, Long id2) {
        authenticateAs(nameOf(id1));
        return chatService.createChat(createChatRequest(id1, id2)).getId();
    }

    // Запрос на создание чата для пары участников.
    private CreateChatRequest createChatRequest(Long id1, Long id2) {
        CreateChatRequest request = new CreateChatRequest();
        request.setFirstUserId(id1);
        request.setSecondUserId(id2);
        return request;
    }

    // Статус участия пользователя в чате (ACTIVE/LEFT).
    private String participationStatus(Long chatId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select status from users_chats where chats_id = ? and user_id = ?",
                String.class, chatId, userId);
    }

    // Сколько чатов у пары (чат, в котором есть оба участника).
    private long pairChatsCount(Long id1, Long id2) {
        return jdbcTemplate.queryForObject(
                "select count(*) from chats c "
                        + "where exists (select 1 from users_chats uc where uc.chats_id = c.id and uc.user_id = ?) "
                        + "and exists (select 1 from users_chats uc2 where uc2.chats_id = c.id and uc2.user_id = ?)",
                Long.class, id1, id2);
    }

    // Чистим за собой: чаты (вместе со связями), затем дружба, подписки,
    // заявки и сами пользователи.
    @AfterEach
    void cleanUp() {
        entityManager.clear();
        List<Long> chatIds = jdbcTemplate.queryForList(
                "select chats_id from users_chats where user_id in (select id from users where name in (?, ?, ?))",
                Long.class, NAME_1, NAME_2, NAME_3);
        if (!chatIds.isEmpty()) {
            chatRepository.deleteAllById(chatIds);
        }
        jdbcTemplate.update(
                "delete from users_chats where user_id in (select id from users where name in (?, ?, ?))",
                NAME_1, NAME_2, NAME_3);
        jdbcTemplate.update(
                "delete from friends where user_id in (select id from users where name in (?, ?, ?)) or friend_id in (select id from users where name in (?, ?, ?))",
                NAME_1, NAME_2, NAME_3, NAME_1, NAME_2, NAME_3);
        jdbcTemplate.update(
                "delete from followers where user_id in (select id from users where name in (?, ?, ?)) or follower_id in (select id from users where name in (?, ?, ?))",
                NAME_1, NAME_2, NAME_3, NAME_1, NAME_2, NAME_3);
        jdbcTemplate.update(
                "delete from friend_requests where user_id in (select id from users where name in (?, ?, ?)) or friend_request_id in (select id from users where name in (?, ?, ?))",
                NAME_1, NAME_2, NAME_3, NAME_1, NAME_2, NAME_3);
        jdbcTemplate.update("delete from users where name in (?, ?, ?)", NAME_1, NAME_2, NAME_3);
        SecurityContextHolder.clearContext();
    }

    // Подменяет текущего пользователя в SecurityContext (как делает JwtTokenFilter).
    private void authenticateAs(String name) {
        Authentication authentication = Mockito.mock(Authentication.class);
        Mockito.doReturn(name).when(authentication).getName();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
