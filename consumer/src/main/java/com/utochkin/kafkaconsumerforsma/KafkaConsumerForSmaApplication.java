package com.utochkin.kafkaconsumerforsma;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения-потребителя: слушает топик событий о постах
 * и рассылает email-уведомления подписчикам автора.
 * <p>
 * {@code @EnableScheduling} — для уборки старых строк доставки
 * (NotificationDeliveryCleanup).
 * <p>
 * {@code @EntityScan} — сущность пользователя лежит в общем модуле common (таблица
 * users общая для producer'а и consumer'а), а она вне пакета этого
 * приложения. Без явного указания пакета Hibernate её не увидит. Пакет
 * указан полным списком: аннотация ОТКЛЮЧАЕТ обычное сканирование от
 * корня приложения, поэтому свои сущности тоже нужно назвать.
 */
@EnableKafka
@EnableScheduling
@EntityScan(basePackages = {"com.utochkin.kafkaconsumerforsma.models", "com.utochkin.common.entity"})
@SpringBootApplication
public class KafkaConsumerForSmaApplication {

    // Запуск Spring Boot-контекста: аргументы командной строки (порт,
    // профиль, параметры Kafka) подхватываются автоматически.
    public static void main(String[] args) {
        SpringApplication.run(KafkaConsumerForSmaApplication.class, args);
    }

}
