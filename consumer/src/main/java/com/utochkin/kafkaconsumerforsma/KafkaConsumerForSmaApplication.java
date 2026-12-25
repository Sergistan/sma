package com.utochkin.kafkaconsumerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения-потребителя: слушает топик событий о постах
 * и рассылает email-уведомления подписчикам автора.
 *
 * @EnableScheduling — для уборки старых строк доставки
 * (NotificationDeliveryCleanup).
 */
@EnableKafka
@EnableScheduling
@SpringBootApplication
public class KafkaConsumerForSmaApplication {

    // Запуск Spring Boot-контекста: аргументы командной строки (порт,
    // профиль, параметры Kafka) подхватываются автоматически.
    public static void main(String[] args) {
        SpringApplication.run(KafkaConsumerForSmaApplication.class, args);
    }

}
