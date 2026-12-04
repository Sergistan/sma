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

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final AuthChannelInterceptor authChannelInterceptor;
    private final ChatSubscriptionInterceptor chatSubscriptionInterceptor;

    // AuthChannelInterceptor проверяет JWT в STOMP-фрейме CONNECT (WebSocket
    // не проходит через сервлетную цепочку безопасности, см. AppConfig).
    // ChatSubscriptionInterceptor проверяет SUBSCRIBE /chat/{id}: читать чат
    // могут только его участники.
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authChannelInterceptor, chatSubscriptionInterceptor);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        // /app — префикс адресации клиентских сообщений методам @MessageMapping;
        // /chat — топики брокера (рассылка событий чата его участникам);
        // /queue — персональные очереди (convertAndSendToUser): клиент
        // подписывается на /user/queue/errors и получает ошибки своих команд.
        config.setApplicationDestinationPrefixes("/app");
        config.enableSimpleBroker("/chat", "/queue");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").withSockJS(); //это HTTP-URL для конечной точки, к которой клиенту WebSocket
        // (или SockJS) необходимо подключиться для подтверждения связи с WebSocket
    }

}
