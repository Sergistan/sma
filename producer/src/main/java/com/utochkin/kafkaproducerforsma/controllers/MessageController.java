package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;
import com.utochkin.kafkaproducerforsma.services.interfaces.MessageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import java.security.Principal;

/**
 * WebSocket (STOMP) эндпоинты чата.
 * Отправитель всегда берётся из аутентифицированного Principal (JWT),
 * а не из тела сообщения — подменить отправителя клиент не может.
 */
@RequiredArgsConstructor
@Controller
public class MessageController {

    private final MessageService messageService;
    // Отправляет ответы в адресацию конкретного чата (/chat/{chatId}), а не
    // всем подряд: трафик видят только участники этого чата.
    private final SimpMessagingTemplate messagingTemplate;

    @RequestMapping("/start")
    public String start() {
        return "start";
    }

    @MessageMapping("/add/{chatId}")
    public void addMessage(@DestinationVariable Long chatId,
                           @Payload @Valid MessageDto messageDTO,
                           Principal principal) {
        // principal.getName() — это subject JWT, то есть настоящее имя отправителя.
        MessageDto saved = messageService.addMessage(chatId, messageDTO, principal.getName());
        messagingTemplate.convertAndSend("/chat/" + chatId, saved);
    }

    @MessageMapping("/delete/{chatId}")
    public void deleteMessage(@DestinationVariable Long chatId,
                              @Payload MessageDeleteIdRequest messageDeleteIdRequest,
                              Principal principal) {
        MessageDeleteIdRequest deleted =
                messageService.deleteById(messageDeleteIdRequest, principal.getName());
        messagingTemplate.convertAndSend("/chat/" + chatId, deleted);
    }

    @MessageMapping("/update/{chatId}")
    public void updateMessage(@DestinationVariable Long chatId,
                              @Payload @Valid UpdateMessageDto updateMessageDto,
                              Principal principal) {
        UpdateMessageDto updated =
                messageService.update(updateMessageDto, principal.getName());
        messagingTemplate.convertAndSend("/chat/" + chatId, updated);
    }

}
