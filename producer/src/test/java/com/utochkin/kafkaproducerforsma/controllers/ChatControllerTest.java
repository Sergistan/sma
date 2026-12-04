package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.config.AppConfig;
import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.models.User;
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
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .alwaysDo(print())
                .build();
    }

    @Test
    @WithMockUser(roles = "USER")
    // Участник получает чат по id.
    void getChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        when(chatService.getChatById(chatDto.getId())).thenReturn(chatDto);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId()))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.lastMessage").value("Msg"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.firstUserId").value(user1.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.secondUserId").value(user2.getId()));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Чужой чат читать нельзя -> 403.
    void getChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getChatById(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId()))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Последнее сообщение своего чата.
    void getLastMessageFromChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        when(chatService.getLastMessage(chatDto.getId())).thenReturn(chatDto.getLastMessage());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId() + "/last-message"))
                .andExpect(status().isOk())
                .andExpect(content().string("Последнее сообщение в чате: Msg"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Последнее сообщение чужого чата -> 403.
    void getLastMessageFromChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getLastMessage(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId() + "/last-message"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Создание чата между друзьями.
    void createChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDtoRequest = new ChatDto(null, null, null, user1.getId(), user2.getId(), null);

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        when(chatService.createChat(chatDtoRequest)).thenReturn(chatDto);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(chatDtoRequest))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().string("Чат с id = 1 создан между пользователями с id = 1 и 2"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Создание чата без участия текущего пользователя -> 403.
    void createChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDtoRequest = new ChatDto(null, null, null, user1.getId(), user2.getId(), null);

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).createChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(chatDtoRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Создание чата не-друзьями -> 400.
    void createChatBadInputDataException() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDtoRequest = new ChatDto(null, null, null, user1.getId(), user2.getId(), null);

        doThrow(new BadInputDataException("У этих пользователей уже есть общий чат")).when(chatService).createChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats")
                        .content(asJsonString(chatDtoRequest))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("У этих пользователей уже есть общий чат"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Удаление чата участником.
    void deleteChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatDto.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string("Чат с id = 1 удалён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Удаление чужого чата -> 403.
    void deleteChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).deleteChatById(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatDto.getId()))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Друг присоединяется к чату.
    void joinChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), null, Set.of(user1));

        when(chatService.joinChat(chatDto.getId())).thenReturn(user2.getId());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatDto.getId() + "/members"))
                .andExpect(status().isOk())
                .andExpect(content().string("Пользователь с id = 2 присоединился к чату с id = 1"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Не-друг не может вступить в чат -> 403.
    void joinChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), null, Set.of(user1));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).joinChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatDto.getId() + "/members"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Вступление в уже заполненный чат -> 400.
    void joinChatBadInputDataException() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), null, Set.of(user1));

        doThrow(new BadInputDataException("В чате уже два участника")).when(chatService).joinChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/chats/" + chatDto.getId() + "/members"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("В чате уже два участника"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Выход из чата.
    void leaveChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        when(chatService.leaveChat(chatDto.getId())).thenReturn(user1.getId());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatDto.getId() + "/members"))
                .andExpect(status().isOk())
                .andExpect(content().string("Пользователь с id = 1 покинул чат с id = 1"));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Выход из чужого чата -> 403.
    void leaveChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).leaveChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/chats/" + chatDto.getId() + "/members"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    // Все чаты (только ADMIN).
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

        ChatDto chatDto1 = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg1", user1.getId(), user2.getId(), Set.of(user1, user2));
        ChatDto chatDto2 = new ChatDto(2L, LocalDateTime.parse("2024-03-20T16:58:22.014357700"), "Msg2", user2.getId(), user3.getId(), Set.of(user2, user3));

        when(chatService.getAllChats(any())).thenReturn(List.of(chatDto1, chatDto2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].createdAt").value("2024-03-19 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].lastMessage").value("Msg1"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].firstUserId").value(user1.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].secondUserId").value(user2.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].createdAt").value("2024-03-20 16:58"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].lastMessage").value("Msg2"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].firstUserId").value(user2.getId()))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].secondUserId").value(user3.getId()));
    }

    @Test
    @WithMockUser(roles = "USER")
    // Все чаты не-админом -> 403.
    void getAllChatsNotAdmin() throws Exception {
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

        ChatDto chatDto1 = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg1", user1.getId(), user2.getId(), Set.of(user1, user2));
        ChatDto chatDto2 = new ChatDto(2L, LocalDateTime.parse("2024-03-20T16:58:22.014357700"), "Msg2", user2.getId(), user3.getId(), Set.of(user2, user3));

        when(chatService.getAllChats(any())).thenReturn(List.of(chatDto1, chatDto2));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "USER")
    // История сообщений своего чата.
    void getAllMessagesInChat() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        MessageDto msg1Dto = new MessageDto(1L, 1L, "1 MSG", user1.getName(), LocalDateTime.parse("2024-03-19T16:58:22.014357700"));
        MessageDto msg2Dto = new MessageDto(2L, 1L, "2 MSG", user2.getName(), LocalDateTime.parse("2024-03-19T16:59:22.014357700"));

        when(chatService.getAllMessagesInChat(chatDto.getId())).thenReturn(List.of(msg1Dto,msg2Dto));

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId() + "/messages"))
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

    @Test
    @WithMockUser(roles = "USER")
    // История чужого чата -> 403.
    void getAllMessagesInChatAccessDenied() throws Exception {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        ChatDto chatDto = new ChatDto(1L, LocalDateTime.parse("2024-03-19T16:58:22.014357700"), "Msg", user1.getId(), user2.getId(), Set.of(user1, user2));

        doThrow(new ForbiddenException("Ошибка: доступ запрещён!")).when(chatService).getAllMessagesInChat(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/chats/" + chatDto.getId() + "/messages"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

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