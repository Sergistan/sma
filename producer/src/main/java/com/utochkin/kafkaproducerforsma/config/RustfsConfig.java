package com.utochkin.kafkaproducerforsma.config;

import com.utochkin.kafkaproducerforsma.props.RustfsProperties;
import io.minio.MinioClient;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Конфигурация S3-клиентов хранилища картинок постов (RustFS, доступ через
 * MinIO Java SDK — это стандартный S3-протокол). Выделена из AppConfig,
 * чтобы тестовые слайсы @WebMvcTest не тянули S3-зависимости.
 * <p>
 * Два клиента: основной — для API-вызовов (upload/delete) по внутреннему
 * адресу, и presign — только для подписи presigned-ссылок по внешнему
 * адресу, который открывает браузер пользователя.
 */
@Configuration
@RequiredArgsConstructor
public class RustfsConfig {

    private final RustfsProperties rustfsProperties;

    // Основной клиент (@Primary): upload/delete картинок по внутреннему
    // адресу хранилища (docker-сеть).
    @Bean
    @Primary
    public MinioClient rustfsClient() {
        return MinioClient.builder()
                .endpoint(rustfsProperties.getUrl())
                .credentials(rustfsProperties.getAccessKey(),
                        rustfsProperties.getSecretKey())
                // Регион (region) задаётся явно: иначе SDK перед каждой подписью
                // запроса ходит за GetBucketLocation на свой endpoint.
                .region(REGION)
                .build();
    }

    // Подпись presigned-ссылки считается локально (сетевых запросов нет),
    // поэтому endpoint этого клиента задаёт хост, который попадёт в ссылку.
    // Регион обязателен по той же причине: без него SDK попытается сходить
    // за GetBucketLocation на внешний адрес, недоступный из контейнера.
    @Bean
    public MinioClient presignRustfsClient() {
        return MinioClient.builder()
                .endpoint(rustfsProperties.getPublicUrl())
                .credentials(rustfsProperties.getAccessKey(),
                        rustfsProperties.getSecretKey())
                .region(REGION)
                .build();
    }

    // Регион S3-совместимого хранилища: us-east-1 — значение по умолчанию
    // для RustFS.
    private static final String REGION = "us-east-1";
}
