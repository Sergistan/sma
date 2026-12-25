package com.utochkin.kafkaproducerforsma.security;

import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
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
@Slf4j
public class AuthChannelInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;

    // Проверяет JWT только в STOMP-фрейме CONNECT и кладёт Authentication
    // в сессию; остальные команды (SEND, SUBSCRIBE, DISCONNECT) проходят
    // без изменений.
    // @Nullable на результате — контракт ChannelInterceptor: возвращая null,
    // перехватчик отбрасывает сообщение (здесь так не делаем, но подпись
    // должна совпадать с оригиналом). @NonNull на параметрах — параметры
    // Spring всегда передаёт непустыми.
    @Override
    @Nullable
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
            // Исключение здесь отклоняет сам фрейм CONNECT: соединение закрывается
            // до того, как будет принят хоть один чат-фрейм.
            String token = extractAccessToken(accessor);
            if (token == null || !isValidAccessToken(token)) {
                throw new MessagingException("Токен доступа отсутствует или недействителен!");
            }
            // Аутентифицированный пользователь становится Principal'ом всей сессии.
            Authentication authentication = jwtTokenProvider.getAuthentication(token);
            accessor.setUser(authentication);
        }
        return message;
    }

    // Проверка access-токена с переводом ошибок JWT в MessagingException:
    // просроченный или подделанный токен — это «недействительный токен»
    // (соединение отклоняется с понятным текстом), а не внутренняя ошибка
    // сервера. В REST-фильтре тот же случай ловится и запрос просто остаётся
    // анонимным; здесь клиент получит отказ в явном виде.
    private boolean isValidAccessToken(final String token) {
        try {
            return jwtTokenProvider.validateAccessToken(token);
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Токен доступа не принят: {}", e.getMessage());
            return false;
        }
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
