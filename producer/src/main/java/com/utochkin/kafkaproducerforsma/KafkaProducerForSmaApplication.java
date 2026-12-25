package com.utochkin.kafkaproducerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения-продюсера: REST API, WebSocket-чат, JWT-безопасность.
 * <p>
 * {@code @EnableCaching} включает кэш постов в Redis, {@code @EnableKafka} —
 * отправку событий, {@code @EnableScheduling} — релей outbox (KafkaOutboxRelay).
 * <p>
 * {@code @EntityScan} — сущность пользователя лежит в общем модуле common (таблица
 * users общая для producer'а и consumer'а), а она вне пакета этого
 * приложения. Без явного указания пакета Hibernate её не увидит. Пакет
 * указан полным списком: аннотация ОТКЛЮЧАЕТ обычное сканирование от
 * корня приложения, поэтому свои сущности тоже нужно назвать.
 */
@EnableCaching
@EnableKafka
@EnableScheduling
@EntityScan(basePackages = {"com.utochkin.kafkaproducerforsma.models", "com.utochkin.common.entity"})
@SpringBootApplication
public class KafkaProducerForSmaApplication {

    // Старт приложения: Spring Boot поднимает REST API, WebSocket-чат,
    // Kafka-продюсер и фоновые задачи (релей outbox).
    public static void main(String[] args) {
        SpringApplication.run(KafkaProducerForSmaApplication.class, args);
    }

}
