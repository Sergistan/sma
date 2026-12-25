package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.GenericMessage;
import org.springframework.messaging.support.MessageBuilder;

import java.util.HashMap;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Правила подписки на топики чатов: участник подписывается свободно,
 * посторонний — отклоняется с персональной ошибкой, служебные подписки
 * (/user/queue/errors) и не-SUBSCRIBE команды не проверяются вовсе.
 * Также проверяется, что сообщения без STOMP-заголовков и SUBSCRIBE без
 * destination проходят без проверки чата.
 * <p>
 * Гарантия класса: чужие чаты нельзя подписать, а посторонний получает
 * отказ в свой /user/queue/errors, а не молчаливый отказ соединения.
 */
@ExtendWith(MockitoExtension.class)
class ChatSubscriptionInterceptorTest {

    @InjectMocks
    private ChatSubscriptionInterceptor interceptor;

    // Канал интерцептор не использует, но по контракту Spring он непустой,
    // поэтому в тестах подставляем заглушку вместо null.
    private final MessageChannel channel = mock(MessageChannel.class);
    @Mock
    private ChatService chatService;
    @Mock
    private SimpMessagingTemplate messagingTemplate;

    // Сборка STOMP-кадра с командой, destination'ом и Principal'ом пользователя:
    // так выглядит кадр, приходящий в интерцептор из WebSocket-потока.
    private Message<?> stompMessage(StompCommand command, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        // Мутабельный leaveMutable: accessor «едет» вместе с сообщением — так же,
        // как его собирает StompSubProtocolHandler в реальном WebSocket-потоке.
        accessor.setLeaveMutable(true);
        accessor.setDestination(destination);
        accessor.setUser(() -> "Sergey");
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    // Участник чата подписывается на его топик — подписка проходит дальше.
    @Test
    void subscribeByChatMemberPassesThrough() {
        Message<?> message = stompMessage(StompCommand.SUBSCRIBE, "/chat/2");
        when(chatService.isChatMember(2L, "Sergey")).thenReturn(true);

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(messagingTemplate);
    }

    // Посторонний не подписывается: сообщение не уходит брокеру (null),
    // а ему лично уведомление в /user/queue/errors.
    @Test
    void subscribeByNonMemberIsRejectedWithPersonalError() {
        Message<?> message = stompMessage(StompCommand.SUBSCRIBE, "/chat/2");
        when(chatService.isChatMember(2L, "Sergey")).thenReturn(false);

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertNull(result);
        verify(messagingTemplate).convertAndSendToUser(eq("Sergey"), eq("/queue/errors"),
                eq("Подписка отклонена: вы не участник чата 2"));
    }

    // Нечисловой id чата — подписка отклонена до обращения к БД.
    @Test
    void subscribeWithMalformedChatIdIsRejected() {
        Message<?> message = stompMessage(StompCommand.SUBSCRIBE, "/chat/abc");

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertNull(result);
        verify(messagingTemplate).convertAndSendToUser(eq("Sergey"), eq("/queue/errors"),
                eq("Подписка отклонена: неверный идентификатор чата (/chat/abc)"));
        verifyNoInteractions(chatService);
    }

    // Служебная подписка /user/queue/errors проходит без проверки чата.
    @Test
    void subscribeToServiceDestinationPassesWithoutChatCheck() {
        Message<?> message = stompMessage(StompCommand.SUBSCRIBE, "/user/queue/errors");

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(chatService, messagingTemplate);
    }

    // Не-SUBSCRIBE команды (SEND в /app/...) интерцептор не трогает:
    // их авторизацию выполняет MessageServiceImpl по Principal.
    @Test
    void nonSubscribeCommandPassesThrough() {
        Message<?> message = stompMessage(StompCommand.SEND, "/app/chats/2/messages");

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(chatService, messagingTemplate);
    }

    // Неаутентифицированная подписка (нет Principal) режется без уведомления.
    @Test
    void subscribeWithoutPrincipalIsRejectedSilently() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setLeaveMutable(true);
        accessor.setDestination("/chat/2");
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertNull(result);
        verifyNoInteractions(chatService, messagingTemplate);
    }

    // Сообщение вообще без STOMP-заголовков (не из WebSocket-фрейма):
    // accessor не создаётся, поэтому подписку проверять нечего — сообщение
    // проходит дальше как есть, без обращений к сервису.
    @Test
    void messageWithoutStompHeadersPassesThrough() {
        Message<?> message = new GenericMessage<>(new byte[0], new HashMap<>());

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(chatService, messagingTemplate);
    }

    // SUBSCRIBE без destination: адреса нет — нечего проверять на доступ
    // к чату, поэтому подписка проходит без запроса в сервис.
    @Test
    void subscribeWithoutDestinationPassesWithoutChatCheck() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setLeaveMutable(true);
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(chatService, messagingTemplate);
    }
}
