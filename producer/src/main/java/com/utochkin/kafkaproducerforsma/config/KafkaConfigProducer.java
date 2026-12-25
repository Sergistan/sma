package com.utochkin.kafkaproducerforsma.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.time.Duration;

/**
 * Объявляет топик уведомлений: 3 партиции позволяют позже масштабировать
 * консьюмер до нескольких инстансов, неделя retention даёт возможность
 * отстающему потребителю догнать пропущенные события.
 */
@Configuration
public class KafkaConfigProducer {

    // Имя топика уведомлений из конфигурации
    // (sma.kafka.topic-notification-user).
    @Value("${sma.kafka.topic-notification-user}")
    private String topic;

    // Декларация топика для KafkaAdmin: применяется при старте, если топика
    // ещё нет (3 партиции, retention 7 дней — обоснование в javadoc класса).
    @Bean
    public NewTopic topic() {
        return TopicBuilder
                .name(topic)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofDays(7).toMillis()))
                .build();
    }

}
