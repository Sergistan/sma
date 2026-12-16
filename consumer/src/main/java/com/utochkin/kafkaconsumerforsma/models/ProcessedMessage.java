package com.utochkin.kafkaconsumerforsma.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Маркер «Kafka-событие уже обработано» (идемпотентность consumer'а).
 * Kafka гарантирует at-least-once: при ребалансе или ретрае то же сообщение
 * может прийти повторно. По eventId (UUID из outbox producer'а) повторная
 * доставка распознаётся и пропускается — подписчики не получают второе
 * такое же письмо.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "processed_messages")
public class ProcessedMessage {

    // eventId из PostCreatedEvent — первичный ключ: вставка дубля падает на PK.
    @Id
    @Column(name = "event_id", length = 64)
    private String eventId;

    // Когда событие было обработано (для диагностики и чистки).
    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt;
}
