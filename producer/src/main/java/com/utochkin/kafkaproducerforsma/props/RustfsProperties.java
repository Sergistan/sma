package com.utochkin.kafkaproducerforsma.props;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Настройки S3-хранилища RustFS из application.yaml (rustfs.*): бакет, endpoint, ключи доступа. */
@Component
@Data
@ConfigurationProperties(prefix = "rustfs")
public class RustfsProperties {

    private String bucket;
    // Внутренний endpoint для API-вызовов (upload/delete) — адрес,
    // по которому producer ходит в хранилище.
    private String url;
    // Внешний endpoint для генерации presigned-ссылок — адрес, который
    // открывает браузер пользователя (хост пробрасывает порт наружу).
    private String publicUrl;
    private String accessKey;
    private String secretKey;

}
