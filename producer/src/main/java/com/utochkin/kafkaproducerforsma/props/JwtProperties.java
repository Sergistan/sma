package com.utochkin.kafkaproducerforsma.props;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Настройки JWT из application.yaml (spring.security.jwt): секрет, время жизни access/refresh. */
@Component
@Data
@ConfigurationProperties(prefix = "spring.security.jwt")
public class JwtProperties {

    private String secret;
    private Duration access;
    private Duration refresh;

}
