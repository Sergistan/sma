package com.utochkin.kafkaconsumerforsma.models;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Строка доставки уведомления: «событие -&gt; подписчик».
 * <p>
 * Строка создаётся ДО отправки письма (со статусом PENDING) и переводится
 * в SENT после успешной отправки. Пока строка PENDING — письмо ещё не
 * доставлено, и повторная обработка события (Kafka-ретрай, ребаланс
 * группы) отправит его заново. Поэтому упавшее письмо не теряется, а уже
 * доставленное (SENT) не дублируется.
 * <p>
 * Составной ключ (событие, адресат) вынесен во встроенный объект
 * NotificationDeliveryId — так же, как у ChatParticipant: колонки ключа
 * описаны в одном месте, а сущность хранит одно поле id.
 */
@Entity
@Table(name = "notification_deliveries")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class NotificationDelivery {

    // Составной ключ (event_id, recipient) — он же primary key таблицы.
    @EmbeddedId
    private NotificationDeliveryId id;

    // PENDING — ждёт отправки, SENT — доставлено.
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private DeliveryStatus status;

    // Когда строка создана (для диагностики и уборки старых доставок).
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    // Когда письмо ушло (заполняется при переводе в SENT).
    @Column(name = "sent_at")
    private LocalDateTime sentAt;
}
