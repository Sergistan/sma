package com.utochkin.kafkaproducerforsma.security;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Аутентифицирует STOMP-команду CONNECT.
 * WebSocket-трафик не проходит через сервлетную цепочку фильтров Spring Security,
 * поэтому JWT проверяется прямо во входящем канале сообщений.
 */
@Component
@RequiredArgsConstructor
public class AuthChannelInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;

    // Проверяет JWT только в STOMP-фрейме CONNECT и кладёт Authentication
    // в сессию; остальные команды (SEND, SUBSCRIBE, DISCONNECT) проходят
    // без изменений.
    @Override
    public Message<?> preSend(final Message<?> message, final MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
            // Исключение здесь отклоняет сам фрейм CONNECT: соединение закрывается
            // до того, как будет принят хоть один чат-фрейм.
            String token = extractAccessToken(accessor);
            if (token == null || !jwtTokenProvider.validateAccessToken(token)) {
                throw new MessagingException("Токен доступа отсутствует или недействителен!");
            }
            // Аутентифицированный пользователь становится Principal'ом всей сессии.
            Authentication authentication = jwtTokenProvider.getAuthentication(token);
            accessor.setUser(authentication);
        }
        return message;
    }

    // Токен Bearer из нативного заголовка Authorization STOMP-фрейма;
    // null — если заголовка нет или он не в формате "Bearer ...".
    private String extractAccessToken(final StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
