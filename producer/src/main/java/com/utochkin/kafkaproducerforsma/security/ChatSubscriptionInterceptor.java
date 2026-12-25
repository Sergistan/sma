package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.security.Principal;

/**
 * Проверяет подписку SUBSCRIBE /chat/{chatId}: читать чат могут только его
 * участники (запись и так проверяется в MessageServiceImpl). Подписка
 * постороннего не доходит до брокера (return null), а самому отправителю
 * уходит персональное уведомление в /user/queue/errors.
 */
@Component
@Slf4j
public class ChatSubscriptionInterceptor implements ChannelInterceptor {

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    // Шаблон SimpMessagingTemplate (brokerTemplate) создаётся той же конфигурацией
    // WebSocket, что регистрирует этот интерцептор, — прямая инъекция даёт
    // цикл бинов на старте. @Lazy подставляет прокси: реальный шаблон
    // разрешается при первой отправке, когда контекст уже собран.
    public ChatSubscriptionInterceptor(ChatService chatService,
                                       @Lazy SimpMessagingTemplate messagingTemplate) {
        this.chatService = chatService;
        this.messagingTemplate = messagingTemplate;
    }

    // Проверяет доступ к чату по SUBSCRIBE: участник читает события,
    // посторонний — нет (сама подписка блокируется, отказ уходит в
    // /user/queue/errors).
    // @Nullable на результате — контракт ChannelInterceptor: null означает
    // «сообщение отбрасывать» (здесь так и делаем при отказе в доступе).
    // @NonNull на параметрах — параметры Spring всегда непустые.
    @Override
    @Nullable
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            return message;
        }
        String destination = accessor.getDestination();
        // Проверяем только топики чатов; служебные подписки
        // (например, /user/queue/errors) пропускаем без проверки.
        if (destination == null || !destination.startsWith("/chat/")) {
            return message;
        }
        Principal user = accessor.getUser();
        if (user == null) {
            // Неаутентифицированная сессия сюда попасть не должна (CONNECT
            // отклоняет AuthChannelInterceptor) — на всякий случай режем.
            log.warn("Подписка SUBSCRIBE {} отклонена: нет аутентифицированного пользователя", destination);
            return null;
        }
        Long chatId = parseChatId(destination);
        if (chatId == null) {
            notifyRejected(user, "Подписка отклонена: неверный идентификатор чата (" + destination + ")");
            return null;
        }
        if (!chatService.isChatMember(chatId, user.getName())) {
            log.warn("Подписка на /chat/{} отклонена: пользователь {} не является участником чата", chatId, user.getName());
            notifyRejected(user, "Подписка отклонена: вы не участник чата " + chatId);
            return null;
        }
        return message;
    }

    // Отказ уходит отправителю персонально в /user/queue/errors —
    // команда не «пропадает молча».
    private void notifyRejected(Principal user, String text) {
        messagingTemplate.convertAndSendToUser(user.getName(), "/queue/errors", text);
    }

    // Идентификатор chatId берётся из хвоста адреса /chat/{id};
    // null — при нечисловом значении.
    private Long parseChatId(String destination) {
        try {
            return Long.valueOf(destination.substring("/chat/".length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
