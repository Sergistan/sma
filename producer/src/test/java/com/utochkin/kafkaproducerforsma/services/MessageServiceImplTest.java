package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.MessageNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.ChatMapper;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.services.impl.MessageServiceImpl;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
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
 * Покрывает правила чата: проверка участия в чате (иначе BadInputDataException)
 * и владение сообщением — удалять/редактировать может только автор.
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
    private ChatService chatService;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private ChatMapper chatMapper;
    @Mock
    private ChatRepository chatRepository;

    // Успешное добавление сообщения участником чата.
    @Test
    void addMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        MessageDto messageDto = MessageDto.builder()
                .chatId(1L)
                .text("Text")
                .senderName("Sergey")
                .sentAt(LocalDateTime.now())
                .build();

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(messageDto.getSentAt())
                .text(messageDto.getText())
                .sender(user1)
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.setMessages(List.of(message));
        chat.setMessages(List.of(message));

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);

        Assertions.assertTrue(chatDto.getUsers().contains(user1));

        when(chatMapper.toChat(chatDto)).thenReturn(chat);
        when(messageMapper.toMessage(messageDto, user1, chat)).thenReturn(message);

        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));

        when(messageRepository.getLastMessageFromChat(chat.getId())).thenReturn("Last msg");
        chat.setLastMessage("Last msg");

        when(messageMapper.toMessageDto(message)).thenReturn(messageDto);

        Assertions.assertEquals(messageDto, messageService.addMessage(1L, messageDto, "Sergey"));
        verify(messageRepository, times(1)).save(message);
        verify(chatRepository, times(1)).save(chat);
    }

    // Не-участник чата не может писать в него (BadInputDataException).
    @Test
    void addMessageBadInputDataException() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), null, user2.getId(), Set.of(user2));

        MessageDto messageDto = MessageDto.builder()
                .chatId(1L)
                .text("Text")
                .senderName("Sergey")
                .sentAt(LocalDateTime.now())
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);

        Assertions.assertFalse(chatDto.getUsers().contains(user1));

        Assertions.assertThrows(BadInputDataException.class, () -> messageService.addMessage(1L, messageDto, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Автор удаляет своё сообщение.
    @Test
    void deleteMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        MessageDeleteIdRequest messageDeleteIdRequest = MessageDeleteIdRequest.builder()
                .idChat(1L)
                .idMessage(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));
        when(chatRepository.findById(1L)).thenReturn(Optional.of(chat));
        when(messageRepository.getLastMessageFromChat(1L)).thenReturn("Last msg");

        Assertions.assertEquals(new MessageDeleteIdRequest(1L, 1L, true),
                messageService.deleteMessage(1L, messageDeleteIdRequest, "Sergey"));
        verify(messageRepository, times(1)).delete(message);
        verify(chatRepository, times(1)).save(chat);
    }

    // Чужое сообщение удалить нельзя, даже будучи участником чата.
    @Test
    void deleteMessageAnotherUsersMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        MessageDeleteIdRequest messageDeleteIdRequest = MessageDeleteIdRequest.builder()
                .idChat(1L)
                .idMessage(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(BadInputDataException.class,
                () -> messageService.deleteMessage(1L, messageDeleteIdRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Удаление несуществующего сообщения -> 404.
    @Test
    void deleteMessageNotFound() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        MessageDeleteIdRequest messageDeleteIdRequest = MessageDeleteIdRequest.builder()
                .idChat(1L)
                .idMessage(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);
        when(messageRepository.findById(1L)).thenReturn(Optional.empty());

        Assertions.assertThrows(MessageNotFoundException.class,
                () -> messageService.deleteMessage(1L, messageDeleteIdRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
    }

    // Автор редактирует своё сообщение.
    @Test
    void updateMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        UpdateMessageDto updateMessageDto = new UpdateMessageDto(1L, chat.getId(), "Updated text", user1.getName(), false);

        Message updateMessage = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text(updateMessageDto.getUpdatedText())
                .sender(user1)
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.setMessages(List.of(message));
        chat.setMessages(List.of(message));

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);

        Assertions.assertTrue(chatDto.getUsers().contains(user1));

        when(messageRepository.findById(updateMessageDto.getId())).thenReturn(Optional.of(message));

        when(messageMapper.update(message, updateMessageDto)).thenReturn(updateMessage);

        when(chatRepository.findById(updateMessageDto.getChatId())).thenReturn(Optional.of(chat));

        when(messageRepository.getLastMessageFromChat(chat.getId())).thenReturn("Last msg");
        chat.setLastMessage("Last msg");

        when(messageMapper.toUpdateMessageDto(updateMessage)).thenReturn(updateMessageDto);
        updateMessageDto.setUpdated(true);
        updateMessageDto.setSenderName(updateMessageDto.getSenderName());

        Assertions.assertEquals(new UpdateMessageDto(1L, chat.getId(), "Updated text", user1.getName(), true),
                messageService.updateMessage(1L, updateMessageDto, "Sergey"));
        verify(messageRepository, times(1)).save(updateMessage);
    }

    // Чужое сообщение редактировать нельзя, даже будучи участником чата.
    @Test
    void updateAnotherUsersMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        UpdateMessageDto updateMessageDto = new UpdateMessageDto(1L, chat.getId(), "Updated text", user2.getName(), false);

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(message));

        Assertions.assertThrows(BadInputDataException.class,
                () -> messageService.updateMessage(1L, updateMessageDto, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Не-участник чата не может редактировать сообщение (проверка доступа).
    @Test
    void updateBadInputDataException() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto = new ChatDto(1L, chat.getCreatedAt(), chat.getLastMessage(), null, user2.getId(), Set.of(user2));

        Message message = Message.builder()
                .id(1L)
                .chat(chat)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user2)
                .build();

        UpdateMessageDto updateMessageDto = new UpdateMessageDto(1L, chat.getId(), "Updated text", user2.getName(), false);

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto);

        Assertions.assertFalse(chatDto.getUsers().contains(user1));

        Assertions.assertThrows(BadInputDataException.class,
                () -> messageService.updateMessage(1L, updateMessageDto, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
    }

    // Сообщение из чужого чата удалить нельзя, даже если оно своё: чат
    // команды берётся из пути назначения, телу фрейма не доверяем.
    // Сценарий: Sergey — участник чата 1, его старое сообщение осталось
    // в чате 2; команда приходит в адрес /app/chats/1/messages/delete.
    @Test
    void deleteMessageFromAnotherChatRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat1 = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        Chat chat2 = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Old msg")
                .users(Set.of(user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto1 = new ChatDto(1L, chat1.getCreatedAt(), chat1.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message messageInChat2 = Message.builder()
                .id(1L)
                .chat(chat2)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        // Тело фрейма «врёт»: idChat=2, хотя команда пришла в адрес чата 1.
        MessageDeleteIdRequest messageDeleteIdRequest = MessageDeleteIdRequest.builder()
                .idChat(2L)
                .idMessage(1L)
                .build();

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto1);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(messageInChat2));

        Assertions.assertThrows(BadInputDataException.class,
                () -> messageService.deleteMessage(1L, messageDeleteIdRequest, "Sergey"));
        verify(messageRepository, never()).delete(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Редактирование сообщения из чужого чата отклоняется по тому же правилу.
    @Test
    void updateMessageFromAnotherChatRejected() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .friends(new HashSet<>())
                .build();

        Chat chat1 = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Last msg")
                .users(Set.of(user1, user2))
                .messages(new ArrayList<>())
                .build();

        Chat chat2 = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Old msg")
                .users(Set.of(user2))
                .messages(new ArrayList<>())
                .build();

        ChatDto chatDto1 = new ChatDto(1L, chat1.getCreatedAt(), chat1.getLastMessage(), user1.getId(), user2.getId(), Set.of(user1, user2));

        Message messageInChat2 = Message.builder()
                .id(1L)
                .chat(chat2)
                .sentAt(LocalDateTime.now())
                .text("Text")
                .sender(user1)
                .build();

        // Тело «врёт»: chatId=2 при команде в адрес чата 1.
        UpdateMessageDto updateMessageDto = new UpdateMessageDto(1L, 2L, "Updated text", user1.getName(), false);

        when(userService.findByName("Sergey")).thenReturn(user1);
        when(chatService.getChatByIdUnchecked(1L)).thenReturn(chatDto1);
        when(messageRepository.findById(1L)).thenReturn(Optional.of(messageInChat2));

        Assertions.assertThrows(BadInputDataException.class,
                () -> messageService.updateMessage(1L, updateMessageDto, "Sergey"));
        verify(messageRepository, never()).save(any(Message.class));
        verify(chatRepository, never()).save(any(Chat.class));
    }

}
