package com.utochkin.kafkaproducerforsma.security;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.GenericMessage;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.HashMap;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Аутентификация STOMP-сессии: CONNECT-кадр обязан нести валидный
 * access-токен в нативном заголовке Authorization.
 * <p>
 * WebSocket-трафик не проходит через сервлетную цепочку Spring Security,
 * поэтому этот интерцептор — единственная точка, где решается, пустит ли
 * клиента в чаты. Покрытие этих веток раньше было нулевым: отказ по
 * отсутствующему или неверному заголовку никто не проверял.
 * <p>
 * Гарантия класса: без валидного Bearer-токена STOMP-соединение не
 * устанавливается, а валидный токен становится Principal'ом сессии.
 */
@ExtendWith(MockitoExtension.class)
class AuthChannelInterceptorTest {

    @InjectMocks
    private AuthChannelInterceptor interceptor;

    // Канал интерцептор не использует, но по контракту Spring он непустой,
    // поэтому в тестах подставляем заглушку вместо null.
    private final MessageChannel channel = mock(MessageChannel.class);
    @Mock
    private JwtTokenProvider jwtTokenProvider;

    // Сборка CONNECT-кадра с нативным заголовком Authorization (или вовсе без него).
    private Message<?> connectMessage(String authorizationHeader) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        // Мутабельный leaveMutable: accessor «едет» вместе с сообщением — так же,
        // как его собирает StompSubProtocolHandler в реальном WebSocket-потоке.
        accessor.setLeaveMutable(true);
        if (authorizationHeader != null) {
            accessor.setNativeHeader("Authorization", authorizationHeader);
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    // Токен, прошедший проверку, становится Principal'ом всей сессии:
    // дальше по этому Principal'у MessageController определяет отправителя.
    @Test
    void connectWithValidTokenSetsPrincipal() {
        Message<?> message = connectMessage("Bearer valid-token");
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                "Sergey", "", List.of());
        when(jwtTokenProvider.validateAccessToken("valid-token")).thenReturn(true);
        when(jwtTokenProvider.getAuthentication("valid-token")).thenReturn(authentication);

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        // Accessor берём из исходного сообщения: результат preSend по
        // контракту @Nullable, и передавать его в getAccessor (который ждёт
        // непустое значение) нельзя.
        StompHeaderAccessor accessor = StompHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        Assertions.assertNotNull(accessor);
        Assertions.assertSame(authentication, accessor.getUser(),
                "Валидный токен должен стать Principal'ом STOMP-сессии");
    }

    // CONNECT без заголовка Authorization — соединение отклоняется.
    @Test
    void connectWithoutAuthorizationHeaderIsRejected() {
        Message<?> message = connectMessage(null);

        MessagingException exception = Assertions.assertThrows(MessagingException.class,
                () -> interceptor.preSend(message, channel));

        Assertions.assertEquals("Токен доступа отсутствует или недействителен!", exception.getMessage());
        // Заголовка нет — проверять нечего: провайдер не трогаем вовсе.
        verifyNoInteractions(jwtTokenProvider);
    }

    // Заголовок есть, но это не Bearer-токен ("Basic ...") — соединение
    // отклоняется, токен провайдеру не передаётся.
    @Test
    void connectWithNonBearerHeaderIsRejected() {
        Message<?> message = connectMessage("Basic dXNlcjpwYXNz");

        Assertions.assertThrows(MessagingException.class, () -> interceptor.preSend(message, channel));

        verify(jwtTokenProvider, never()).validateAccessToken(anyString());
    }

    // Bearer-заголовок с токеном, который провайдер считает недействительным.
    @Test
    void connectWithInvalidTokenIsRejected() {
        Message<?> message = connectMessage("Bearer invalid-token");
        when(jwtTokenProvider.validateAccessToken("invalid-token")).thenReturn(false);

        Assertions.assertThrows(MessagingException.class, () -> interceptor.preSend(message, channel));

        verify(jwtTokenProvider, never()).getAuthentication(anyString());
    }

    // Префикс "Bearer " без самого токена: строка пустая, провайдер её
    // отвергает — соединение не устанавливается.
    @Test
    void connectWithEmptyBearerTokenIsRejected() {
        Message<?> message = connectMessage("Bearer ");
        when(jwtTokenProvider.validateAccessToken("")).thenReturn(false);

        Assertions.assertThrows(MessagingException.class, () -> interceptor.preSend(message, channel));
    }

    // Битый (не JWT) токен: провайдер бросает JwtException, а интерцептор
    // переводит его в MessagingException — соединение закрывается с понятным
    // текстом «токен недействителен», а не с внутренней ошибкой разбора JWT.
    @Test
    void connectWithMalformedTokenIsRejected() {
        Message<?> message = connectMessage("Bearer not-a-jwt");
        when(jwtTokenProvider.validateAccessToken("not-a-jwt")).thenThrow(new JwtException("malformed"));

        MessagingException exception = Assertions.assertThrows(MessagingException.class,
                () -> interceptor.preSend(message, channel));

        Assertions.assertEquals("Токен доступа отсутствует или недействителен!", exception.getMessage());
        verify(jwtTokenProvider, never()).getAuthentication(anyString());
    }

    // Остальные команды (SEND, SUBSCRIBE, DISCONNECT) интерцептор не трогает:
    // их авторизацию выполняют другие участники (ChatSubscriptionInterceptor,
    // MessageServiceImpl).
    @Test
    void nonConnectCommandPassesThrough() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setLeaveMutable(true);
        accessor.setDestination("/app/chats/2/messages");
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(jwtTokenProvider);
    }

    // Сообщение вообще без STOMP-заголовков (не из STOMP-канала) —
    // пропускается как есть.
    @Test
    void messageWithoutStompHeadersPassesThrough() {
        Message<?> message = new GenericMessage<>(new byte[0], new HashMap<>());

        Message<?> result = interceptor.preSend(message, channel);

        Assertions.assertSame(message, result);
        verifyNoInteractions(jwtTokenProvider);
    }
}
