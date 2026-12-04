package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Релей outbox: периодически забирает неотправленные события и публикует их
 * в Kafka. Отделяет запись события (в транзакции бизнеса) от доставки в брокер.
 * Семантика at-least-once: если процесс упал ПОСЛЕ send, но ДО пометки
 * sentAt, запись уйдёт повторно — consumer дедупит по eventId.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class KafkaOutboxRelay {

    // Размер пачки за один проход: достаточно, чтобы не грузить брокера.
    private static final int BATCH_SIZE = 100;
    // Ждём подтверждения брокера не дольше 10 секунд на сообщение.
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final OutboxMessageRepository outboxMessageRepository;
    private final KafkaTemplate<Long, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;

    // Транзакция держит лок (FOR UPDATE SKIP LOCKED) на строках до конца
    // прохода: пока релей шлёт и помечает, другие проходы/инстансы эти строки
    // не тронут. Транзакция НЕ обязана быть атомарной с отправкой — потому и
    // допустим дубль при падении между send и коммитом (см. класс javadoc).
    // Интервал настраивается свойством: в it-тестах релей «усыпляется»,
    // чтобы не гоняться с тестом за одну и ту же outbox-запись.
    @Scheduled(fixedDelayString = "${sma.outbox.relay.fixed-delay-ms:5000}")
    @Transactional
    public void dispatchPending() {
        List<OutboxMessage> batch = outboxMessageRepository.lockPendingBatch(BATCH_SIZE);
        for (OutboxMessage message : batch) {
            send(message);
        }
        // Уборка (housekeeping): физически удаляем давно отправленные записи.
        int removed = outboxMessageRepository.deleteSentOlderThanWeek();
        if (removed > 0) {
            log.info("Outbox housekeeping: removed {} sent records older than a week", removed);
        }
    }

    // Отправка одной записи: ждём подтверждения брокера (acks) и только потом
    // помечаем sentAt; при ошибке запись остаётся unsent и уйдёт в следующем
    // проходе.
    private void send(OutboxMessage message) {
        PostDto postDto = deserialize(message);
        // Битый payload уже помечен отправленным — пустое событие без eventId
        // в Kafka не публикуем.
        if (postDto == null) {
            return;
        }
        try {
            kafkaTemplate.send(message.getTopic(), message.getMessageKey(), postDto)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            message.setSentAt(LocalDateTime.now());
            outboxMessageRepository.save(message);
            log.info("Outbox event {} sent to topic {}", message.getEventId(), message.getTopic());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Outbox event {} interrupted, will retry", message.getEventId());
        } catch (Exception e) {
            log.error("Outbox event {} failed to send, will retry: {}", message.getEventId(), e.getMessage());
        }
    }

    // Десериализация payload обратно в PostDto для KafkaTemplate.
    private PostDto deserialize(OutboxMessage message) {
        try {
            return objectMapper.readValue(message.getPayload(), PostDto.class);
        } catch (JsonProcessingException e) {
            // Повреждённый payload будет ретраиться бесконечно — пометим его
            // отправленным, чтобы не блокировать очередь (лог оставит след).
            log.error("Outbox event {} has unparsable payload, skipping: {}", message.getEventId(), e.getMessage());
            message.setSentAt(LocalDateTime.now());
            outboxMessageRepository.save(message);
            return null;
        }
    }
}
