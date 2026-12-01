package com.utochlin.kafkaconsumerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Точка входа приложения-потребителя: слушает топик событий о постах
 * и рассылает email-уведомления подписчикам автора.
 */
@EnableKafka
@SpringBootApplication
public class KafkaConsumerForSmaApplication {

    public static void main(String[] args) {
        SpringApplication.run(KafkaConsumerForSmaApplication.class, args);
    }

}
