package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Релей outbox: периодически забирает не отправленные события и публикует их
 * в Kafka. Отделяет запись события (в транзакции бизнеса) от доставки в брокер.
 * Семантика at-least-once: если процесс упал ПОСЛЕ send, но ДО пометки
 * sentAt, запись уйдёт повторно — consumer дедупит по eventId.
 * <p>
 * <h2>Проход релея: что происходит и почему именно так</h2>
 * <p>
 * Раньше проход выглядел так: одна транзакция на весь батч — SELECT ... FOR
 * UPDATE SKIP LOCKED, затем отправка каждой записи в Kafka (с ожиданием
 * подтверждения брокера до 10 секунд на запись), и только в конце транзакции
 * фиксируется sent_at. Проблема была не в самой блокировке, а в её
 * длительности: транзакция БД жила всё время сетевых отправок. При
 * недоступном брокере один проход растягивался на десятки секунд на запись
 * (до 100 записей — минуты), и всё это время в базе висели блокировки строк
 * таблицы outbox_messages: любая другая работа с ней (уборка, разбор
 * состояния) ждала бы конца прохода.
 * <p>
 * Теперь проход разбит на короткие транзакции, и НИ ОДНА из них не
 * пересекается с сетевым вызовом:
 * <p>
 * <ol>
 *   <li><b>ЗАХВАТ</b> (короткая транзакция): выбираются неотправленные записи
 *       (sent_at IS NULL), которые сейчас не заняты другим релеем, и в этой же
 *       транзакции им ставится claimed_at = now(). Выбор идёт с
 *       FOR UPDATE SKIP LOCKED: строки заблокированы до конца транзакции, а
 *       занятые другим релеем пропускаются. Захват живёт в ДАННЫХ, а не
 *       только в блокировке строки, поэтому транзакцию можно завершить сразу
 *       и не держать во время отправки. Захват протухает через
 *       CLAIM_TIMEOUT_SECONDS — это запись, которую релей не успел
 *       освободить (например, процесс упал).</li>
 *   <li><b>ОТПРАВКА</b> (без транзакции): каждая запись публикуется в Kafka,
 *       подтверждение брокера ожидается отдельно (до 10 секунд на запись).
 *       Транзакции БД в этот момент нет: сетевой вызов не держит ни
 *       соединения с базой, ни блокировок строк.</li>
 *   <li><b>ОТМЕТКА</b> (короткая транзакция): после подтверждения брокера
 *       запись помечается отправленной (sent_at = now(), claimed_at = null).
 *       Если отправка не удалась, захват освобождается (claimed_at = null) —
 *       запись снова попадёт в батч ближайшего прохода, не дожидаясь
 *       таймаута.</li>
 * </ol>
 * <p>
 * Что это даёт:
 * <ul>
 *   <li>транзакция БД никогда не пересекается с сетевым вызовом: её
 *       содержимое — пара UPDATE'ов, то есть миллисекунды;</li>
 *   <li>два инстанса producer'а не отправят одну запись дважды: строки на
 *       время захвата заблокированы (FOR UPDATE SKIP LOCKED), а занятость
 *       остаётся в данных (claimed_at) — в отличие от блокировки строки,
 *       которая живёт только до конца транзакции;</li>
 *   <li>падение процесса между отправкой и отметкой даёт повтор события
 *       (at-least-once) — ровно то, ради чего consumer дедупит по паре
 *       (событие, подписчик);</li>
 *   <li>падение процесса после захвата, но до отправки, не теряет
 *       событие: через CLAIM_TIMEOUT_SECONDS захват протухнет, и запись
 *       снова попадёт в батч.</li>
 * </ul>
 * <p>
 * Плата: если релей упал после захвата, запись ждёт истечения таймаута
 * захвата перед следующей попыткой. Поэтому таймаут заведомо больше
 * худшего времени одного прохода (100 записей по 10 секунд), а на обычной
 * неудачной отправке захват освобождается сразу и ожидания не будет.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class KafkaOutboxRelay {

    // Размер пачки за один проход: достаточно, чтобы не грузить брокера.
    private static final int BATCH_SIZE = 100;
    // Ждём подтверждения брокера не дольше 10 секунд на сообщение.
    private static final long SEND_TIMEOUT_SECONDS = 10;
    // Таймаут захвата: через сколько секунд запись, занятая релеем, считается
    // «забытой» и берётся снова. Заведомо больше худшего времени прохода
    // (100 записей по 10 секунд), чтобы два релея не забрали одну запись
    // одновременно даже при очень медленном брокере.
    private static final int CLAIM_TIMEOUT_SECONDS = 1800;

    private final OutboxMessageRepository outboxMessageRepository;
    private final KafkaTemplate<Long, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    // Короткие транзакции для захвата, отметки и уборки: сетевой вызов
    // (отправка в Kafka) намеренно остаётся ВНЕ транзакции.
    private final TransactionTemplate transactionTemplate;

    // Один проход релея: захват батча -> отправка каждой записи -> уборка.
    // Интервал настраивается свойством: в it-тестах релей «усыпляется»,
    // чтобы не гоняться с тестом за одну и ту же outbox-запись.
    @Scheduled(fixedDelayString = "${sma.outbox.relay.fixed-delay-ms:5000}")
    public void dispatchPending() {
        List<OutboxMessage> batch = claimBatch();
        for (OutboxMessage message : batch) {
            send(message);
        }
        cleanupOldSentRecords();
    }

    // Шаг 1 — захват: ОДНА короткая транзакция выбирает батч и помечает его
    // записи как «в работе». Выбор и захват обязаны быть в одной транзакции:
    // если бы они шли раздельно, между «прочитал» и «пометил» было бы окно,
    // в котором запись ещё не занята — и второй релей взял бы её же.
    //
    // Транзакция заканчивается ДО отправки: блокировки строк с неё снимаются,
    // а занятость остаётся в данных (claimed_at), поэтому другие релеи её
    // не видят.
    private List<OutboxMessage> claimBatch() {
        return transactionTemplate.execute(status -> {
            List<OutboxMessage> pending =
                    outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS);
            if (pending.isEmpty()) {
                return List.of();
            }
            // Захват в той же транзакции, что и выбор: строки заблокированы
            // (FOR UPDATE SKIP LOCKED), поэтому метку ставит именно тот релей,
            // который их выбрал.
            List<Long> ids = pending.stream().map(OutboxMessage::getId).toList();
            int claimed = outboxMessageRepository.claim(ids);
            if (claimed < ids.size()) {
                // Под блокировкой строк такая ситуация невозможна: значит,
                // метку успел поставить другой релей (или запись удалилась
                // уборкой) — это уже разбираемый случай двойной доставки.
                log.warn("Захват {} из {} записей не применился: записи успели взять другие релеи", claimed, ids.size());
            }
            return pending;
        });
    }

    // Шаг 2. Отправка одной записи: ждём подтверждения брокера (acks) и только потом
    // помечаем sentAt; при ошибке запись остаётся unsent и уйдёт в следующем
    // проходе. Транзакции БД здесь нет намеренно — см. javadoc класса.
    private void send(OutboxMessage message) {
        PostCreatedOrChangeEvent event = deserialize(message);
        // Битый payload уже помечен отправленным — пустое событие без eventId
        // в Kafka не публикуем.
        if (event == null) {
            return;
        }
        try {
            kafkaTemplate.send(message.getTopic(), message.getMessageKey(), event)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            markSent(message.getId());
            log.info("Событие outbox {} отправлено в топик {}", message.getEventId(), message.getTopic());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            releaseClaim(message.getId());
            log.error("Отправка события outbox {} прервана, попытка будет повторена", message.getEventId());
        } catch (Exception e) {
            releaseClaim(message.getId());
            log.error("Не удалось отправить событие outbox {}, попытка будет повторена: {}", message.getEventId(), e.getMessage());
        }
    }

    // Шаг 3 — отметка «отправлено»: короткая транзакция (одна UPDATE-команда).
    // Ноль затронутых строк означает, что запись уже была помечена
    // отправленной (повторная доставка) или удалена уборкой, — это
    // диагностический сигнал, а не ошибка: событие в Kafka уже ушло.
    //
    // TransactionTemplate.execute() в Spring помечен @Nullable, поэтому
    // «int updated = execute(...)» — это распаковка potentially-null значения
    // (IDEA справедливо предупреждает о NPE). Лямбда возвращает int, а не
    // null, поэтому requireNonNull — это контракт, а не проверка: значение
    // всегда есть, а «null» означал бы сбой транзакционного менеджера.
    private void markSent(Long messageId) {
        int updated = Objects.requireNonNull(
                transactionTemplate.execute(status -> outboxMessageRepository.markSent(messageId)),
                "Отметка «отправлено» вернула null");
        if (updated == 0) {
            log.warn("Отметка «отправлено» не применилась к записи {}: запись уже помечена отправленной (возможна повторная доставка события)", messageId);
        }
    }

    // Захват освобождается после неудачной отправки: запись снова попадёт
    // в батч ближайшего прохода, не дожидаясь таймаута захвата.
    // Ноль затронутых строк — запись уже отправлена или удалена, освобождать
    // нечего.
    private void releaseClaim(Long messageId) {
        int updated = Objects.requireNonNull(
                transactionTemplate.execute(status -> outboxMessageRepository.releaseClaim(messageId)),
                "Освобождение захвата вернуло null");
        if (updated == 0) {
            log.debug("Захват записи {} не освобождён: запись уже отправлена или удалена", messageId);
        }
    }

    // Уборка (housekeeping): физически удаляем давно отправленные записи.
    // Отдельная короткая транзакция — массовый DELETE требует транзакции.
    private void cleanupOldSentRecords() {
        int removed = Objects.requireNonNull(
                transactionTemplate.execute(status -> outboxMessageRepository.deleteSentOlderThanWeek()),
                "Уборка outbox вернула null");
        if (removed > 0) {
            log.info("Очистка outbox: удалено {} отправленных записей старше недели", removed);
        }
    }

    // Десериализация payload обратно в событие для KafkaTemplate.
    private PostCreatedOrChangeEvent deserialize(OutboxMessage message) {
        try {
            return objectMapper.readValue(message.getPayload(), PostCreatedOrChangeEvent.class);
        } catch (JsonProcessingException e) {
            // Повреждённый payload будет ретраиться бесконечно — пометим его
            // отправленным, чтобы не блокировать очередь (лог оставит след).
            log.error("Событие outbox {} содержит нечитаемый payload, пропускается: {}", message.getEventId(), e.getMessage());
            markSent(message.getId());
            return null;
        }
    }
}
