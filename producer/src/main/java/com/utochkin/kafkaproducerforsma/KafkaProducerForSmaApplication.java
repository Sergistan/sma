package com.utochkin.kafkaproducerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Точка входа приложения-продюсера: REST API, WebSocket-чат, JWT-безопасность.
 * @EnableCaching включает кэш постов в Redis, @EnableKafka — отправку событий.
 */
@EnableCaching
@EnableKafka
@SpringBootApplication
public class KafkaProducerForSmaApplication {

    public static void main(String[] args) {
        SpringApplication.run(KafkaProducerForSmaApplication.class, args);
    }

}
