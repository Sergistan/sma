package com.utochkin.kafkaproducerforsma.props;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Настройки S3-хранилища RustFS из application.yaml (rustfs.*): бакет,
 * endpoint'ы и ключи доступа. Два endpoint'а нужны, потому что producer ходит
 * в хранилище по внутренней docker-сети, а браузер — по внешнему адресу.
 */
@Component
@Data
@ConfigurationProperties(prefix = "rustfs")
public class RustfsProperties {

    // Бакет для картинок постов: имя бакета в RustFS.
    private String bucket;
    // Внутренний endpoint для API-вызовов (upload/delete) — адрес,
    // по которому producer ходит в хранилище.
    private String url;
    // Внешний endpoint для генерации presigned-ссылок — адрес, который
    // открывает браузер пользователя (хост пробрасывает порт наружу).
    private String publicUrl;
    // Ключ доступа к хранилищу (логин S3-совместимого API).
    private String accessKey;
    // Секретный ключ к хранилищу (пароль S3-совместимого API).
    private String secretKey;

}
