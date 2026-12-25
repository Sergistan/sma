package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.DeliveryStatus;
import com.utochkin.kafkaconsumerforsma.models.NotificationDelivery;
import com.utochkin.kafkaconsumerforsma.models.NotificationDeliveryId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Строки доставки уведомлений: «событие -&gt; подписчик».
 * <p>
 * Заменяет прежний маркер «событие обработано»: строки живут по одной на
 * пару (событие, адресат), поэтому недоставленное письмо можно повторить,
 * не отправляя заново уже доставленные.
 * <p>
 * Транзакции здесь не объявляются — как и в producer'овском
 * OutboxMessageRepository. Методы @Modifying требуют ПИШУЩЕЙ транзакции
 * (методы репозитория по умолчанию read-only), поэтому её даёт вызывающий
 * код: сервис рассылки и уборка работают через TransactionTemplate, а
 * тесты — в своей транзакции (@DataJpaTest) либо в явном шаблоне.
 * Без транзакции вызов insertIgnore/markStatus/deleteSentOlderThan
 * завершился бы ошибкой «Executing an update/delete query».
 */
@Repository
public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, NotificationDeliveryId> {

    // Атомарное создание строки доставки: 1 — строку создали мы,
    // 0 — такая строка уже есть (письмо уже уходило или уходит).
    // Ноль — нормальное состояние при повторной обработке события и при
    // гонке двух обработчиков, поэтому вызывающий код логирует его как
    // debug, а не как ошибку.
    @Modifying
    @Query(value = "insert into notification_deliveries (event_id, recipient, status, created_at) "
            + "values (:eventId, :recipient, 'PENDING', now()) on conflict do nothing",
            nativeQuery = true)
    int insertIgnore(@Param("eventId") String eventId, @Param("recipient") String recipient);

    // Сколько строк по событию уже есть: 0 означает «событие ещё не
    // обрабатывалось» (строки создаются только при первой обработке).
    //
    // Запрос явный, а не производный от имени метода: ключ встроенный,
    // поэтому путь к его полю — id.eventId, а производные запросы такой путь
    // не строят.
    @Query("select count(d) from NotificationDelivery d where d.id.eventId = :eventId")
    long countByEventId(@Param("eventId") String eventId);

    // Строки, которые ещё не доставлены: их и нужно отправлять (или
    // отправлять повторно после сбоя).
    //
    // Запрос явный по той же причине, что и countByEventId: ключ встроенный.
    @Query("select d from NotificationDelivery d where d.id.eventId = :eventId and d.status = :status "
            + "order by d.createdAt asc")
    List<NotificationDelivery> findByEventIdAndStatusOrderByCreatedAtAsc(@Param("eventId") String eventId,
                                                                         @Param("status") DeliveryStatus status);

    // Отметка «доставлено»: статус и время отправки фиксируются после
    // успешной передачи письма в SMTP.
    //
    // Возвращается число обновлённых строк: 0 — строка уже не была PENDING
    // (письмо отмечено другим обработчиком или строка убрана уборкой).
    //
    // clearAutomatically: массовый UPDATE не обновляет сущности в контексте
    // персистентности — без очистки загруженная ранее строка осталась бы
    // PENDING в памяти даже после SENT в БД.
    // flushAutomatically: перед UPDATE выталкиваются отложенные изменения
    // сессии — запрос должен видеть актуальное состояние.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update NotificationDelivery d set d.status = :status, d.sentAt = :sentAt "
            + "where d.id.eventId = :eventId and d.id.recipient = :recipient")
    int markStatus(@Param("eventId") String eventId, @Param("recipient") String recipient,
                   @Param("status") DeliveryStatus status, @Param("sentAt") LocalDateTime sentAt);

    // Уборка: доставленные строки (SENT) старше отсечки удаляются —
    // иначе таблица растёт бесконечно. Недоставленные (PENDING) не
    // трогаем: это очередь повторной доставки.
    //
    // Флаги @Modifying — те же, что и в producer'овском OutboxMessageRepository:
    // clearAutomatically убирает из контекста удалённые сущности,
    // flushAutomatically выталкивает отложенные изменения перед DELETE.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from notification_deliveries where status = 'SENT' and created_at < :cutoff",
            nativeQuery = true)
    int deleteSentOlderThan(@Param("cutoff") LocalDateTime cutoff);
}
