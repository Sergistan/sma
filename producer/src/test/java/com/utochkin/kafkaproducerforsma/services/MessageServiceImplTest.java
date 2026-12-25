package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.DeleteMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.MessageNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ChatParticipant;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.services.impl.MessageServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import com.utochkin.kafkaproducerforsma.utils.ChatFixtures;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;

/**
 * Правила работы с сообщениями: писать в чат может только активный участник,
 * а удалять и редактировать сообщение — только его автор.
 *
 * Гарантия класса: чужая переписка не редактируется и не удаляется по
 * поддельному chatId из тела запроса — чат всегда берётся из пути назначения.
 */
@ExtendWith(MockitoExtension.class)
class MessageServiceImplTest {

    @InjectMocks
    private MessageServiceImpl messageService;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private UserService userService;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private ChatRepository chatRepository;

    // Успешное добавление сообщения участником чата: сообщение сохраняется,
    // а последнее сообщение чата обновляется под новое.
    @Test
    void addMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        SendMessageRequest sendMessageRequest = SendMessageRequest.builder()
                .text("Text")
                .build();

        MessageResponse messageResponse = MessageResponse.builder()
                .id(1L)
                .chatId(1L)
                .text(sendMessageRequest.getText())
                .senderName("Sergey")
                .sentAt(LocalDateTime.now())
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(messageResponse.getSentAt())
                .text(sendMessageRequest.getText())
                .sender(user1)
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        Assertions.assertTrue(chat.getActiveMemberIds().contains(user1.getId()));

        when(messageMapper.toMessage(sendMessageRequest, user1, chat)).thenReturn(message);

        when(messageRepository.getLastMessageFromChat(chat.getId())).thenReturn("Последнее сообщение");
        chat.setLastMessage("Последнее сообщение");

        when(messageMapper.toResponse(message)).thenReturn(messageResponse);

        Assertions.assertEquals(messageResponse, messageService.addMessage(1L, sendMessageRequest, "Sergey"));
        verify(messageRepository, times(1)).save(message);
        // Чат managed: lastMessage закоммитит dirty checking, явного save нет.
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Не-участник чата не может писать в него (ForbiddenException, как в ChatServiceImpl).
    @Test
    void addMessageNotMemberForbidden() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user2))
                .build();

        SendMessageRequest sendMessageRequest = SendMessageRequest.builder()
                .text("Text")
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        Assertions.assertFalse(chat.getActiveMemberIds().contains(user1.getId()));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.addMessage(1L, sendMessageRequest, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Вышедший из чата писать в него не может: его строка участия помечена
    // LEFT, а доступ к переписке есть только у активных участников.
    @Test
    void addMessageFromLeftParticipantForbidden() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(Set.of(ChatParticipant.builder()
                        .user(user1)
                        .status(ParticipantStatus.LEFT)
                        .build()))
                .build();

        SendMessageRequest sendMessageRequest = SendMessageRequest.builder()
                .text("Text")
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.addMessage(1L, sendMessageRequest, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Автор удаляет своё сообщение: удаляется сама запись, а чат остаётся жив.
    @Test
    void deleteMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));
        when(messageRepository.getLastMessageFromChat(1L)).thenReturn("Последнее сообщение");

        Assertions.assertEquals(new DeleteMessageResponse(1L, 1L, true),
                messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, times(1)).delete(message);
        // Чат managed: lastMessage закоммитит dirty checking, явного save нет.
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Чужое сообщение удалить нельзя, даже будучи участником чата.
    @Test
    void deleteMessageAnotherUsersMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Сообщение-сирота (чат удалён, ссылка обнулена) удалить нельзя:
    // оно не принадлежит ни одному чату.
    @Test
    void deleteMessageWithoutChatRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        // У сообщения нет чата — принадлежность к чату команды не проверяется.
        Message message = Message.builder()
                .id(1L)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Сообщение без автора удалить нельзя: непонятно, чьё оно.
    @Test
    void deleteMessageWithoutSenderRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        // Чат сообщения совпадает с чатом команды, а вот автора нет.
        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .build();

        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Удаление несуществующего сообщения -> 404: клиенту нужен внятный ответ,
    // а не «успех» вхолостую.
    @Test
    void deleteMessageNotFound() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.empty());

        Assertions.assertThrows(MessageNotFoundException.class,
                () -> messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Автор редактирует своё сообщение: текст меняется, а признак updated
    // проставляет сервис, а не маппер.
    @Test
    void updateMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        UpdateMessageRequest updateMessageRequest = UpdateMessageRequest.builder()
                .id(1L)
                .updatedText("Обновлённый текст")
                .build();

        Message updateMessage = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text(updateMessageRequest.getUpdatedText())
                .sender(user1)
                .build();

        // Маппер признак updated не выставляет — это делает сервис.
        UpdateMessageResponse updateMessageResponse = UpdateMessageResponse.builder()
                .id(1L)
                .chatId(chat.getId())
                .updatedText(updateMessageRequest.getUpdatedText())
                .senderName(user1.getName())
                .updated(false)
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        Assertions.assertTrue(chat.getActiveMemberIds().contains(user1.getId()));

        when(messageRepository.findById(updateMessageRequest.getId())).thenReturn(Optional.of(message));

        when(messageMapper.update(message, updateMessageRequest)).thenReturn(updateMessage);

        when(messageRepository.getLastMessageFromChat(chat.getId())).thenReturn("Последнее сообщение");
        chat.setLastMessage("Последнее сообщение");

        when(messageMapper.toUpdateResponse(updateMessage)).thenReturn(updateMessageResponse);

        Assertions.assertEquals(new UpdateMessageResponse(1L, chat.getId(), "Обновлённый текст", user1.getName(), true),
                messageService.updateMessage(1L, updateMessageRequest, "Sergey"));
        // Managed-сущность: правку закоммитит dirty checking, явного save нет.
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Чужое сообщение редактировать нельзя, даже будучи участником чата.
    @Test
    void updateAnotherUsersMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        UpdateMessageRequest updateMessageRequest = UpdateMessageRequest.builder()
                .id(1L)
                .updatedText("Обновлённый текст")
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.updateMessage(1L, updateMessageRequest, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Не-участник чата не может редактировать сообщение (проверка доступа).
    @Test
    void updateMessageNotMemberForbidden() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user2))
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        UpdateMessageRequest updateMessageRequest = UpdateMessageRequest.builder()
                .id(1L)
                .updatedText("Обновлённый текст")
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        Assertions.assertFalse(chat.getActiveMemberIds().contains(user1.getId()));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.updateMessage(1L, updateMessageRequest, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Сообщение из чужого чата удалить нельзя, даже если оно своё: чат команды
    // берётся из пути назначения, телу фрейма не доверяем. Сценарий: Sergey —
    // участник чата 1, его старое сообщение осталось в чате 2.
    @Test
    void deleteMessageFromAnotherChatRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat1 = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Chat chat2 = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Старое сообщение")
                .participants(ChatFixtures.participants(user2))
                .build();

        Message messageInChat2 = Message.builder()
                .id(1L)
                .chat(chat2)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        // Тело фрейма несёт только id сообщения; чат берётся из пути (чат 1),
        // а само сообщение лежит в чате 2.
        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                .messageId(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat1));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(messageInChat2));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.deleteMessage(1L, deleteMessageRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Редактирование сообщения из чужого чата отклоняется по тому же правилу.
    @Test
    void updateMessageFromAnotherChatRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat1 = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Последнее сообщение")
                .participants(ChatFixtures.participants(user1, user2))
                .build();

        Chat chat2 = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Старое сообщение")
                .participants(ChatFixtures.participants(user2))
                .build();

        Message messageInChat2 = Message.builder()
                .id(1L)
                .chat(chat2)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        // Команда пришла в адрес чата 1, а сообщение лежит в чате 2.
        UpdateMessageRequest updateMessageRequest = UpdateMessageRequest.builder()
                .id(1L)
                .updatedText("Обновлённый текст")
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat1));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(messageInChat2));

        Assertions.assertThrows(ForbiddenException.class,
                () -> messageService.updateMessage(1L, updateMessageRequest, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }
}
