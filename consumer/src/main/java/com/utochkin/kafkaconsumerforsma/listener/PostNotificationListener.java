package com.utochkin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Тонкий адаптер между Kafka и бизнес-логикой: держит типы Kafka (запись,
 * ключ, смещение) у себя, чтобы сервис рассылки оставался чистым от Kafka.
 * Исключение из сервиса наружу не перехватывается — это сигнал Kafka
 * повторить запись и вернуть недоставленные письма.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PostNotificationListener {

    private final PostService postService;

    // Обработчик события о создании поста: ключ записи — id автора, значение —
    // само событие. Решение о том, кому и что отправлять, принимает сервис.
    //
    // Идентификатор id нужен KafkaListenerEndpointRegistry: тест DLT стартует
    // контейнер по имени, а auto-startup=false не даёт ему подняться раньше
    // готовности.
    // Группа — явная, из конфига (spring.kafka.consumer.group-id): без неё
    // Spring использовал id как group.id, и настройка из конфига не
    // действовала бы вовсе (а переименование id тихо сбрасывало бы
    // смещения группы). idIsGroup=false фиксирует это намерение явно.
    @KafkaListener(id = "post-notification",
            idIsGroup = false,
            groupId = "${spring.kafka.consumer.group-id}",
            topics = "${sma.kafka.topic-notification-user}")
    public void handlePostNotification(ConsumerRecord<Long, PostCreatedOrChangeEvent> record) {
        // Ключ записи record.key() — это id автора поста (продюсер шлёт его
        // ключом сообщения).
        log.info("Получено уведомление о посте: authorId = {}, partition = {}, offset = {}",
                record.key(), record.partition(), record.offset());
        postService.notifySubscribersAboutPost(record.key(), record.value());
    }
}
