package com.utochkin.kafkaproducerforsma.config;

import com.utochkin.kafkaproducerforsma.security.AuthChannelInterceptor;
import com.utochkin.kafkaproducerforsma.security.ChatSubscriptionInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Конфигурация WebSocket/STOMP: эндпоинт /ws (SockJS), префикс клиентских
 * сообщений /app и простой брокер на /chat (рассылка событий чата) и /queue
 * (персональные очереди ошибок). Подключает перехватчики входящего канала:
 * AuthChannelInterceptor проверяет JWT в STOMP-фрейме CONNECT (WebSocket
 * не проходит через сервлетную цепочку безопасности), ChatSubscriptionInterceptor
 * разрешает подписку на /chat/{id} только участникам чата.
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final AuthChannelInterceptor authChannelInterceptor;
    private final ChatSubscriptionInterceptor chatSubscriptionInterceptor;

    // Интерцептор AuthChannelInterceptor проверяет JWT в STOMP-фрейме CONNECT
    // (WebSocket не проходит через сервлетную цепочку безопасности,
    // см. AppConfig).
    // Интерцептор ChatSubscriptionInterceptor проверяет SUBSCRIBE /chat/{id}:
    // читать чат могут только его участники.
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authChannelInterceptor, chatSubscriptionInterceptor);
    }

    // Маршрутификация сообщений: /app — входящие от клиентов к методам
    // @MessageMapping, /chat и /queue — исходящие топики простого брокера.
    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        // Префикс /app — адресация клиентских сообщений методам @MessageMapping
        // (входящие сообщения: клиент → сервер);
        // Префикс /chat — топики брокера (рассылка событий чата его участникам,
        // исходящие сообщения: сервер → клиенты);
        // Префикс /queue — персональные очереди (convertAndSendToUser): клиент
        // подписывается на /user/queue/errors и получает ошибки своих команд
        // (сервер → клиент).
        config.setApplicationDestinationPrefixes("/app");
        config.enableSimpleBroker("/chat", "/queue");
    }

    // Точка входа WebSocket: HTTP-хендшейк по /ws (SockJS-фолбэк для
    // окружений без WebSocket).
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Адрес /ws — HTTP-URL хендшейка: по нему клиент (или SockJS-фолбэк)
        // устанавливает WebSocket-соединение перед STOMP-сессией.
        registry.addEndpoint("/ws").withSockJS();
    }

}
