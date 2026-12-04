package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;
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
 * WebSocket (STOMP) эндпоинты чата.
 * Отправитель всегда берётся из аутентифицированного Principal (JWT),
 * а не из тела сообщения — подменить отправителя клиент не может.
 * Отказы (не участник чата, не автор сообщения) не «пропадают молча»:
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

    @GetMapping("/start")
    public String start() {
        return "start";
    }

    @MessageMapping("/chats/{chatId}/messages")
    public void addMessage(@DestinationVariable Long chatId,
                           @Payload @Valid MessageDto messageDto,
                           Principal principal) {
        // principal.getName() — это subject JWT, то есть настоящее имя отправителя.
        try {
            MessageDto saved = messageService.addMessage(chatId, messageDto, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, saved);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    @MessageMapping("/chats/{chatId}/messages/delete")
    public void deleteMessage(@DestinationVariable Long chatId,
                              @Payload MessageDeleteIdRequest messageDeleteIdRequest,
                              Principal principal) {
        try {
            // chatId из пути — источник правды: телу фрейма доверять нельзя.
            MessageDeleteIdRequest deleted =
                    messageService.deleteMessage(chatId, messageDeleteIdRequest, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, deleted);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    @MessageMapping("/chats/{chatId}/messages/update")
    public void updateMessage(@DestinationVariable Long chatId,
                              @Payload @Valid UpdateMessageDto updateMessageDto,
                              Principal principal) {
        try {
            // chatId из пути — источник правды: телу фрейма доверять нельзя.
            UpdateMessageDto updated =
                    messageService.updateMessage(chatId, updateMessageDto, principal.getName());
            messagingTemplate.convertAndSend("/chat/" + chatId, updated);
        } catch (Exception e) {
            sendErrorToUser(principal, e);
        }
    }

    // Персональное уведомление об отказе: уходит только отправителю команды
    // (например, «Отправитель не состоит в этом чате»), остальные чат не видят.
    private void sendErrorToUser(Principal principal, Exception e) {
        log.warn("Chat command from {} rejected: {}", principal.getName(), e.getMessage());
        messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/errors",
                "Отклонено: " + e.getMessage());
    }

}
