package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.DeleteMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.services.interfaces.MessageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.security.Principal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты STOMP-контроллера чата: проверяется, что успешные команды
 * рассылаются в топик чата /chat/{chatId}, а отказы сервиса не «пропадают
 * молча» — текст ошибки уходит только отправителю в /user/queue/errors.
 * Отправитель всегда берётся из Principal: подмена имени невозможна.
 */
@ExtendWith(MockitoExtension.class)
class MessageControllerTest {

    @Mock
    private MessageService messageService;
    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private MessageController messageController;

    // Источник имени отправителя — Principal STOMP-сессии: getName() = subject JWT.
    private final Principal principal = () -> "Sergey";

    // Id чата, в котором выполняются все STOMP-команды: один и тот же для
    // всех сценариев, чтобы проверки рассылки не зависели от конкретного чата.
    private static final Long CHAT_ID = 5L;

    // Отправка сообщения: ответ уходит всем участникам чата.
    @Test
    void addMessageDeliversResponseToChatTopic() {
        SendMessageRequest request = SendMessageRequest.builder().text("Привет").build();
        MessageResponse response = MessageResponse.builder().id(1L).build();
        when(messageService.addMessage(CHAT_ID, request, "Sergey")).thenReturn(response);

        messageController.addMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, times(1)).convertAndSend("/chat/5", response);
        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }

    // Отказ сервиса (не участник чата): ошибка — только отправителю, в чат
    // ничего не уходит.
    @Test
    void addMessageFailureNotifiesOnlySender() {
        SendMessageRequest request = SendMessageRequest.builder().text("Привет").build();
        when(messageService.addMessage(CHAT_ID, request, "Sergey"))
                .thenThrow(new ForbiddenException("Отправитель не состоит в этом чате"));

        messageController.addMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
        verify(messagingTemplate, times(1)).convertAndSendToUser("Sergey", "/queue/errors",
                "Отклонено: Отправитель не состоит в этом чате");
    }

    // Удаление сообщения: результат рассылается в топик чата.
    @Test
    void deleteMessageDeliversResponseToChatTopic() {
        DeleteMessageRequest request = DeleteMessageRequest.builder().messageId(10L).build();
        DeleteMessageResponse response = new DeleteMessageResponse(10L, CHAT_ID, true);
        when(messageService.deleteMessage(CHAT_ID, request, "Sergey")).thenReturn(response);

        messageController.deleteMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, times(1)).convertAndSend("/chat/5", response);
        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }

    // Удаление чужого сообщения: отказ уходит только отправителю.
    @Test
    void deleteMessageFailureNotifiesOnlySender() {
        DeleteMessageRequest request = DeleteMessageRequest.builder().messageId(10L).build();
        when(messageService.deleteMessage(CHAT_ID, request, "Sergey"))
                .thenThrow(new ForbiddenException("Отправитель не является автором сообщения"));

        messageController.deleteMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
        verify(messagingTemplate, times(1)).convertAndSendToUser("Sergey", "/queue/errors",
                "Отклонено: Отправитель не является автором сообщения");
    }

    // Редактирование сообщения: результат рассылается в топик чата.
    @Test
    void updateMessageDeliversResponseToChatTopic() {
        UpdateMessageRequest request = UpdateMessageRequest.builder().id(10L).updatedText("Нов").build();
        UpdateMessageResponse response = UpdateMessageResponse.builder().id(10L).build();
        when(messageService.updateMessage(CHAT_ID, request, "Sergey")).thenReturn(response);

        messageController.updateMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, times(1)).convertAndSend("/chat/5", response);
        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }

    // Редактирование чужого сообщения: отказ уходит только отправителю.
    @Test
    void updateMessageFailureNotifiesOnlySender() {
        UpdateMessageRequest request = UpdateMessageRequest.builder().id(10L).updatedText("Нов").build();
        when(messageService.updateMessage(CHAT_ID, request, "Sergey"))
                .thenThrow(new ForbiddenException("Сообщение не принадлежит этому чату"));

        messageController.updateMessage(CHAT_ID, request, principal);

        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
        verify(messagingTemplate, times(1)).convertAndSendToUser("Sergey", "/queue/errors",
                "Отклонено: Сообщение не принадлежит этому чату");
    }
}
