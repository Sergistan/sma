package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.DeleteMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.MessageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;

/**
 * Эндпоинты чата по протоколу WebSocket (STOMP).
 * Отправитель всегда берётся из аутентифицированного Principal (JWT),
 * а чат — из адреса назначения фрейма, а не из тела сообщения: подменить
 * ни отправителя, ни чат клиент не может.
 * Отказы (ни участник чата, ни автор сообщения) не «пропадают молча»:
 * текст ошибки уходит отправителю в персональную очередь /user/queue/errors.
 */
@Slf4j
@RequiredArgsConstructor
@Controller
public class MessageController {

    private final MessageService messageService;
    // Отправляет ответы в адресацию конкретного чата (/chat/{chatId}), а не
    // всем подряд: трафик видят только участники этого чата.
    private final SimpMessagingTemplate messagingTemplate;

    // Ответ health-check'а: страница start.html грузит именно его, чтобы
    // убедиться, что STOMP-эндпоинт живой.
    private static final String START_RESPONSE = "start";

    // Проверка живости STOMP-эндпоинта: ответ приходит, если соединение
    // и обработчик настроены правильно.
    @GetMapping("/start")
    public String start() {
        return START_RESPONSE;
    }

    // Имя отправителя — это subject JWT (principal.getName()): подменить
    // его клиент не может.
    @MessageMapping("/chats/{chatId}/messages")
    public void addMessage(@DestinationVariable Long chatId,
                           @Payload @Valid SendMessageRequest request,
                           Principal principal) {
        try {
            MessageResponse saved = messageService.addMessage(chatId, request, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, saved);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    // Источник правды — chatId из пути: телу фрейма доверять нельзя.
    @MessageMapping("/chats/{chatId}/messages/delete")
    public void deleteMessage(@DestinationVariable Long chatId,
                              @Payload @Valid DeleteMessageRequest request,
                              Principal principal) {
        try {
            DeleteMessageResponse deleted =
                    messageService.deleteMessage(chatId, request, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, deleted);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    // Источник правды — chatId из пути: телу фрейма доверять нельзя.
    @MessageMapping("/chats/{chatId}/messages/update")
    public void updateMessage(@DestinationVariable Long chatId,
                              @Payload @Valid UpdateMessageRequest request,
                              Principal principal) {
        try {
            UpdateMessageResponse updated =
                    messageService.updateMessage(chatId, request, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, updated);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    // Персональное уведомление об отказе: уходит только отправителю команды
    // (например, «Отправитель не состоит в этом чате»), остальные чат не видят.
    private void sendErrorToUser(Principal principal, Exception e) {
        log.warn("Команда чата от {} отклонена: {}", principal.getName(), e.getMessage());
        messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/errors",
                "Отклонено: " + e.getMessage());
    }

}
