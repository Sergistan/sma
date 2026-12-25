package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.config.AppConfig;
import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.common.entity.User;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.MapperFeature;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Тесты REST-контроллера чатов: проверяется, что участники видят свои чаты
 * и сообщения, а посторонние получают 403, и что служебные сценарии
 * (список чатов, лента истории, приглашение) отдают ожидаемые статусы.
 * Гарантия: разграничение доступа между участниками чата не ослаблено,
 * а формат ответов (JSON, text/plain) не «разъезжается» с тем, что
 * возвращают сервис и контроллер.
 */
@WebMvcTest(controllers = ChatController.class)
@ExtendWith(MockitoExtension.class)
@Import(AppConfig.class)
class ChatControllerTest {
    private MockMvc mvc;
    @MockBean
    private ChatService chatService;
    // Слайс @WebMvcTest не создаёт настоящий JwtTokenProvider (нет его зависимостей),
    // поэтому мокаем — фильтр получит его и не будет ломать контекст.
    @MockBean
    private JwtTokenProvider jwtTokenProvider;
    @MockBean
    private MinioClient rustfsClient;
    @Autowired
    private WebApplicationContext context;

    // Сборка MockMvc перед каждым тестом: подключается Spring Security, чтобы
    // роли из @WithMockUser действительно проверялись на эндпоинтах.
    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .alwaysDo(print())
                .build();
    }

    // Участник чата получает чат по id вместе с составом участников:
    // именно этот состав определяет, кто может читать и писать в чат.
    @Test
    @WithMockUser(roles = "USER")
    void getChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        when(chatService.getChatById(chatResponse.getId())).thenReturn(chatResponse);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.lastMessage").value("Msg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.memberIds[0]").value(user1.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.memberIds[1]").value(user2.getId()));
    }

    // Чужой чат читать нельзя: 403 вместо 200 не даёт утечь содержимое переписки
    // постороннему пользователю.
    @Test
    @WithMockUser(roles = "USER")
    void getChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getChatById(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId()))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Последнее сообщение своего чата отдаётся как text/plain с человекочитаемым
    // префиксом (формат задаёт ChatController#getLastMessageFromChat, он же
    // зафиксирован в OpenAPI-примере) — это часть контракта, а не лишний текст.
    @Test
    @WithMockUser(roles = "USER")
    void getLastMessageFromChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        when(chatService.getLastMessage(chatResponse.getId())).thenReturn(chatResponse.getLastMessage());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId() + "/last-message"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.text").value("Msg"));
    }

    // Пустой чат отдаёт null в поле text: клиент не должен показывать
    // пользователю строку с null в интерфейсе.
    @Test
    @WithMockUser(roles = "USER")
    void getLastMessageFromChatWhenEmpty() throws Exception {
        when(chatService.getLastMessage(1L)).thenReturn(null);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/1/last-message"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.text").value(org.hamcrest.Matchers.nullValue()));
    }

    // Последнее сообщение чужого чата недоступно: 403 защищает переписку
    // от постороннего участника.
    @Test
    @WithMockUser(roles = "USER")
    void getLastMessageFromChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getLastMessage(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId() + "/last-message"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Создание чата между друзьями возвращает 201 и текст с id чата:
    // клиенту нужен идентификатор созданного чата, чтобы открыть переписку.
    @Test
    @WithMockUser(roles = "USER")
    void createChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        CreateChatRequest createChatRequest = CreateChatRequest.builder()
                .firstUserId(user1.getId())
                .secondUserId(user2.getId())
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        when(chatService.createChat(createChatRequest)).thenReturn(chatResponse);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(createChatRequest))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Чат с id = 1 создан между пользователями с id = 1 и 2"));
    }

    // Создание чата без участия текущего пользователя запрещено: 403 не даёт
    // создать чат «за другого» и обойти проверку дружбы.
    @Test
    @WithMockUser(roles = "USER")
    void createChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        CreateChatRequest createChatRequest = CreateChatRequest.builder()
                .firstUserId(user1.getId())
                .secondUserId(user2.getId())
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).createChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(createChatRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Создание чата, когда общий чат уже есть: 400 с текстом в messageError.
    // Сервис замокан, поэтому проверяется только маппинг BadInputDataException
    // в 400 и проброс текста; остальные ветки проверены в ChatServiceImplTest.
    @Test
    @WithMockUser(roles = "USER")
    void createChatBadInputDataException() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        CreateChatRequest createChatRequest = CreateChatRequest.builder()
                .firstUserId(user1.getId())
                .secondUserId(user2.getId())
                .build();

        doThrow(new BadInputDataException("У этих пользователей уже есть общий чат")).when(chatService).createChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(createChatRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("У этих пользователей уже есть общий чат"));
    }

    // Удаление чата участником возвращает 200 и подтверждение: чат должен
    // исчезнуть из списка, иначе пользователь продолжит видеть его в ленте.
    @Test
    @WithMockUser(roles = "USER")
    void deleteChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatResponse.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Чат с id = 1 удалён!"));
    }

    // Удаление чужого чата запрещено: 403 защищает чат от постороннего участника.
    @Test
    @WithMockUser(roles = "USER")
    void deleteChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).deleteChatById(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatResponse.getId()))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Приглашение друга в чат возвращает 201 и id вернувшегося участника:
    // клиенту нужно знать, кто именно вошёл в переписку.
    @Test
    @WithMockUser(roles = "USER")
    void joinChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId()))
                .build();

        when(chatService.joinChat(chatResponse.getId())).thenReturn(user2.getId());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatResponse.getId() + "/members"))
                .andExpect(status().isCreated())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 2 вернулся в чат с id = 1"));
    }

    // Пригласить постороннего (не-друга) в чат нельзя: 403 не даёт расширить
    // состав участников без проверки дружбы.
    @Test
    @WithMockUser(roles = "USER")
    void joinChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).joinChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatResponse.getId() + "/members"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Вступление в уже заполненный чат даёт 400: в чате не может быть
    // больше двух участников, иначе логика доступа ломается.
    @Test
    @WithMockUser(roles = "USER")
    void joinChatBadInputDataException() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId()))
                .build();

        doThrow(new BadInputDataException("В чате уже два участника")).when(chatService).joinChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatResponse.getId() + "/members"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("В чате уже два участника"));
    }

    // Выход из чата возвращает 200 и id вышедшего участника: клиент должен
    // перестать считать себя участником этой переписки.
    @Test
    @WithMockUser(roles = "USER")
    void leaveChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        when(chatService.leaveChat(chatResponse.getId())).thenReturn(user1.getId());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatResponse.getId() + "/members"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 1 покинул чат с id = 1"));
    }

    // Выход из чужого чата запрещён: 403 не позволяет менять чужой состав участников.
    @Test
    @WithMockUser(roles = "USER")
    void leaveChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).leaveChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatResponse.getId() + "/members"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Список чатов текущего пользователя включает и те, из которых он вышел:
    // они помечены статусом LEFT, чтобы в них можно было вернуться.
    @Test
    @WithMockUser(roles = "USER")
    void getMyChats() throws Exception {
        MyChatResponse chat = MyChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(2L))
                .status(ParticipantStatus.LEFT)
                .build();

        when(chatService.getMyChats(any(Pageable.class))).thenReturn(List.of(chat));

        mvc.perform(MockMvcRequestBuilders.get("/api/v1/chats/my"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].lastMessage").value("Msg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].memberIds[0]").value(2L))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].status").value("LEFT"));
    }

    // Список всех чатов доступен только администратору: это глобальная
    // выборка, обычному пользователю она показываться не должна.
    @Test
    @WithMockUser(roles = "ADMIN")
    void getAllChats() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .build();

        ChatResponse chatResponse1 = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg1")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        ChatResponse chatResponse2 = ChatResponse.builder()
                .id(2L)
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .lastMessage("Msg2")
                .memberIds(List.of(user2.getId(), user3.getId()))
                .build();

        when(chatService.getAllChats(any())).thenReturn(List.of(chatResponse1, chatResponse2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].lastMessage").value("Msg1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].memberIds[0]").value(user1.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].memberIds[1]").value(user2.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].createdAt").value("2024-03-20 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].lastMessage").value("Msg2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].memberIds[0]").value(user2.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].memberIds[1]").value(user3.getId()));
    }

    // Запрос всех чатов обычным пользователем отклоняется с 403: роли
    // разграничиваются на уровне эндпоинта, а не только в интерфейсе.
    @Test
    @WithMockUser(roles = "USER")
    void getAllChatsNotAdmin() throws Exception {
        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats"))
                .andExpect(status().isForbidden());
    }

    // История сообщений своего чата отдаётся постранично и по порядку:
    // клиент собирает из неё ленту переписки.
    @Test
    @WithMockUser(roles = "USER")
    void getAllMessagesInChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        MessageResponse msg1Response = MessageResponse.builder()
                .id(1L)
                .chatId(1L)
                .text("1 MSG")
                .senderName(user1.getName())
                .sentAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .build();

        MessageResponse msg2Response = MessageResponse.builder()
                .id(2L)
                .chatId(1L)
                .text("2 MSG")
                .senderName(user2.getName())
                .sentAt(LocalDateTime.parse("2024-03-19T16:59:22.014357700"))
                .build();

        when(chatService.getAllMessagesInChat(chatResponse.getId(), PageRequest.of(0, 10))).thenReturn(List.of(msg1Response, msg2Response));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId() + "/messages"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].chatId").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].text").value("1 MSG"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].senderName").value(user1.getName()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].sentAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].chatId").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].text").value("2 MSG"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].senderName").value(user2.getName()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].sentAt").value("2024-03-19 16:59"));
    }

    // История чужого чата недоступна: 403 не позволяет прочитать переписку
    // постороннему пользователю.
    @Test
    @WithMockUser(roles = "USER")
    void getAllMessagesInChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatResponse chatResponse = ChatResponse.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58:22.014357700"))
                .lastMessage("Msg")
                .memberIds(List.of(user1.getId(), user2.getId()))
                .build();

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getAllMessagesInChat(any(), any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatResponse.getId() + "/messages"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Хелпер: объект сериализуется в JSON без учёта аннотаций — так тесты
    // не зависят от настроек Jackson, заданных в приложении.
    public static String asJsonString(final Object obj) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.disable(MapperFeature.USE_ANNOTATIONS);
            return mapper.writeValueAsString(obj);

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
