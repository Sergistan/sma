package com.utochkin.kafkaproducerforsma.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Запись outbox-паттерна: событие, которое должно уйти в Kafka.
 * Пишется в ТОЙ ЖЕ транзакции, что и бизнес-данные (OutboxService.append),
 * поэтому коммит поста и события атомарны: не бывает поста без события
 * и события без поста. Релей (KafkaOutboxRelay) отправляет запись после
 * коммита и помечает её через sentAt.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(name = "outbox_messages")
public class OutboxMessage {

    // Технический первичный ключ — порядок доставки берётся по нему.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // UUID события: по нему consumer дедупит повторы доставки.
    @Column(name = "event_id", nullable = false, unique = true, length = 64)
    private String eventId;

    // Топик Kafka, в который релей отправит payload.
    @Column(name = "topic", nullable = false)
    private String topic;

    // Ключ сообщения (id автора) — партиционирование по автору.
    @Column(name = "message_key", nullable = false)
    private Long messageKey;

    // Сериализованное в JSON событие PostCreatedOrChangeEvent: между записью и
    // отправкой хранится как строка, чтобы событие не зависело от живых
    // сущностей.
    @Column(name = "payload", nullable = false, columnDefinition = "text")
    private String payload;

    // Когда запись создана (для диагностики задержки релея).
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    // Заполнено после успешной отправки в Kafka; null = ещё не отправлено.
    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    // Захват релея: метка «запись взята в работу». Ставится в короткой
    // транзакции перед отправкой и снимается после неё, поэтому транзакция
    // БД не держится во время сетевого вызова. Непустое значение означает
    // «релей занят этой записью»; протухший захват (старше таймаута) означает
    // «релей упал» — запись снова берётся в работу.
    @Column(name = "claimed_at")
    private LocalDateTime claimedAt;
}
