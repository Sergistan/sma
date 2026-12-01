package com.utochkin.kafkaproducerforsma.config;

import com.utochkin.kafkaproducerforsma.props.MinioProperties;
import io.minio.MinioClient;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурация клиента MinIO (S3-совместимое хранилище картинок постов).
 * Выделена из AppConfig, чтобы тестовые слайсы @WebMvcTest не тянули
 * MinIO-зависимости.
 */
@Configuration
@RequiredArgsConstructor
public class MinioConfig {

    private final MinioProperties minioProperties;

    @Bean
    public MinioClient minioClient() {
        return MinioClient.builder()
                .endpoint(minioProperties.getUrl())
                .credentials(minioProperties.getAccessKey(),
                        minioProperties.getSecretKey())
                .build();
    }
}
