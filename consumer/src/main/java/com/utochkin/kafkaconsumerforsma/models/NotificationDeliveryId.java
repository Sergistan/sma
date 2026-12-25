package com.utochkin.kafkaconsumerforsma.models;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/**
 * Составной ключ строки доставки: пара «событие + подписчик».
 * <p>
 * Это тот же ключ, что и у primary key таблицы notification_deliveries
 * (event_id, recipient), поэтому один подписчик может получить одно и то же
 * письмо только один раз: повторная доставка того же события тому же
 * адресату не создаёт второй строки.
 * <p>
 * Ключ сделан встроенным (@Embeddable) — так же, как составной ключ участия
 * в чате (ChatParticipantId): колонки ключа описаны в одном месте, а в
 * сущности лежит одно поле id вместо двух @Id-полей.
 */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class NotificationDeliveryId implements Serializable {

    // Идентификатор события (eventId из PostCreatedOrChangeEvent).
    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    // Адресат письма (email подписчика).
    @Column(name = "recipient", nullable = false)
    private String recipient;
}
