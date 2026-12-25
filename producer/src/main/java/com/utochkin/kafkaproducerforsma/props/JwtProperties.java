package com.utochkin.kafkaproducerforsma.props;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Настройки JWT из application.yaml (spring.security.jwt): секрет подписи и
 * время жизни access/refresh-токенов. Значения приходят из конфигурации,
 * чтобы секрет не хранился в коде.
 */
@Component
@Data
@ConfigurationProperties(prefix = "spring.security.jwt")
public class JwtProperties {

    // Секрет подписи HS256: минимум 256 бит, иначе ключ не примет JJWT.
    private String secret;
    // Время жизни access-токена: короткое, чтобы отзыв роли был быстрым.
    private Duration access;
    // Время жизни refresh-токена: долгое, он используется только для /refresh.
    private Duration refresh;

}
