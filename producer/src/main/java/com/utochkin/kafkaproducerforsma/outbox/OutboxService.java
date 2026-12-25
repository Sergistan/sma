package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Запись событий в outbox (transactional outbox pattern).
 * Вместо прямой отправки в Kafka бизнес-код пишет событие в таблицу внутри
 * своей транзакции — отправкой занимается KafkaOutboxRelay после коммита.
 * Так исключается dual-write: не бывает «пост в БД есть, событие потерялось»
 * (падение между коммитом и send) и наоборот.
 */
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxMessageRepository outboxMessageRepository;
    // Объект ObjectMapper из Spring-контекста уже настроен (JSR-310 для LocalDateTime).
    private final ObjectMapper objectMapper;

    // Транзакция с Propagation.MANDATORY: запись возможна ТОЛЬКО внутри
    // бизнес-транзакции — иначе потеряется весь смысл outbox
    // (атомарность с бизнес-данными).
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String topic, Long messageKey, PostCreatedOrChangeEvent event) {
        // Уникальный eventId дедупит событие на стороне consumer: повторы доставки
        // (ретраи релея, ребаланс) не должны оборачиваться дублями писем.
        event.setEventId(UUID.randomUUID().toString());

        OutboxMessage message = OutboxMessage.builder()
                .eventId(event.getEventId())
                .topic(topic)
                .messageKey(messageKey)
                .payload(serialize(event))
                .createdAt(LocalDateTime.now())
                .build();
        outboxMessageRepository.save(message);
    }

    // Сериализация события в JSON для хранения в payload.
    private String serialize(PostCreatedOrChangeEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            // Не должно происходить: PostCreatedOrChangeEvent — простой Jackson-DTO.
            throw new IllegalStateException("Не удалось сериализовать событие о созданном/изменённом посте", e);
        }
    }
}
