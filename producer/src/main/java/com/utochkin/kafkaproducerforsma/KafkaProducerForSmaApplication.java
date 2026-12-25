package com.utochkin.kafkaproducerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения-продюсера: REST API, WebSocket-чат, JWT-безопасность.
 * @EnableCaching включает кэш постов в Redis, @EnableKafka — отправку событий,
 * @EnableScheduling — релей outbox (KafkaOutboxRelay).
 */
@EnableCaching
@EnableKafka
@EnableScheduling
@SpringBootApplication
public class KafkaProducerForSmaApplication {

    // Старт приложения: Spring Boot поднимает REST API, WebSocket-чат,
    // Kafka-продюсер и фоновые задачи (релей outbox).
    public static void main(String[] args) {
        SpringApplication.run(KafkaProducerForSmaApplication.class, args);
    }

}
