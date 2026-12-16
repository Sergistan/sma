package com.utochkin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Тонкий адаптер между Kafka и бизнес-логикой: держит типы Kafka (запись,
 * ключ, оффсет) у себя, чтобы сервис рассылки оставался чистым от Kafka.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PostNotificationListener {

    private final PostService postService;

    // id нужен KafkaListenerEndpointRegistry: тест DLT стартует контейнер
    // по имени, а auto-startup=false не даёт ему подняться раньше готовности.
    @KafkaListener(id = "post-notification", topics = "${sma.kafka.topic-notification-user}")
    public void handlePostNotification(ConsumerRecord<Long, PostCreatedEvent> record) {
        // record.key() — это id автора поста (продюсер шлёт его ключом сообщения).
        log.info("Получено уведомление о посте: authorId = {}, partition = {}, offset = {}",
                record.key(), record.partition(), record.offset());
        postService.notifySubscribersAboutPost(record.key(), record.value());
    }
}
