package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Интеграционные тесты запросов репозитория outbox на настоящем postgres.
 * <p>
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 * <p>
 * Запросы релея работают на сыром SQL, поэтому моками их не проверить:
 * findPendingBatch (отбор батча), claim (захват), markSent/releaseClaim
 * (отметка и освобождение захвата) и deleteSentOlderThanWeek (удаление по
 * возрасту sent_at) — все на настоящей БД.
 * <p>
 * Гарантии: батч релея содержит только неотправленные и не занятые другим
 * релеем записи в порядке доставки, захват виден всем инстансам, а уборка
 * удаляет лишь давно отправленные — неотправленное событие ещё должно
 * уйти в Kafka.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OutboxMessageRepositoryTest {

    private static final String TOPIC = "topic-notification-user";
    private static final int CLAIM_TIMEOUT_SECONDS = 1800;

    @Autowired
    private OutboxMessageRepository outboxMessageRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    // Запись outbox; sentAt = null — ещё не отправлена.
    private OutboxMessage record(String eventId, LocalDateTime sentAt) {
        return outboxMessageRepository.save(OutboxMessage.builder()
                .eventId(eventId)
                .topic(TOPIC)
                .messageKey(1L)
                .payload("{}")
                .createdAt(LocalDateTime.now())
                .sentAt(sentAt)
                .build());
    }

    // Сколько строк с таким eventId лежит в БД физически. Проверяем через SQL,
    // а не через findById: массовый нативный DELETE не синхронизирует
    // persistence context, и findById вернул бы удалённую сущность из кэша.
    private int countRows(String eventId) {
        // count(*) всегда возвращает ровно одну строку, поэтому значение
        // непустое: null-ветки здесь быть не может.
        return jdbcTemplate.queryForObject(
                "select count(*) from outbox_messages where event_id = ?", Integer.class, eventId);
    }

    // Стоит ли на записи метка захвата (claimed_at): нативные UPDATE'ы не
    // синхронизируют persistence context, поэтому читаем состояние через SQL.
    // Проверяем сам факт наличия метки (claimed_at is not null), а не её
    // значение: так тест не зависит от того, nullable ли в Spring контракт
    // queryForObject, и не ломается на «непустом» значении.
    private boolean hasClaim(Long id) {
        // Метка есть, если claimed_at не пустой. Запрос всегда возвращает
        // ровно одну строку (id существует), поэтому значение непустое.
        return jdbcTemplate.queryForObject(
                "select claimed_at is not null from outbox_messages where id = ?", Boolean.class, id);
    }

    // Батч релея — только неотправленные записи, по возрастанию id
    // (порядок доставки берётся по нему). Уже отправленные в батч не
    // попадают: они больше не нужны релею.
    @Test
    void findPendingBatchReturnsOnlyUnsentRecordsInIdOrder() {
        OutboxMessage sent = record("event-sent", LocalDateTime.now());
        OutboxMessage first = record("event-first", null);
        OutboxMessage second = record("event-second", null);

        List<OutboxMessage> batch = outboxMessageRepository.findPendingBatch(10, CLAIM_TIMEOUT_SECONDS);

        Assertions.assertEquals(List.of(first.getId(), second.getId()),
                batch.stream().map(OutboxMessage::getId).toList());
        Assertions.assertTrue(batch.stream().noneMatch(m -> m.getId().equals(sent.getId())),
                "Отправленные записи в батч попадать не должны");
    }

    // Батч ограничен по размеру (BATCH_SIZE релея): лишние записи ждут
    // следующего прохода, а не теряются.
    @Test
    void findPendingBatchRespectsLimit() {
        record("event-1", null);
        record("event-2", null);
        record("event-3", null);

        List<OutboxMessage> batch = outboxMessageRepository.findPendingBatch(2, CLAIM_TIMEOUT_SECONDS);

        Assertions.assertEquals(2, batch.size(), "Батч не должен превышать limit");
    }

    // Захваченная запись не попадает в батч другого релея: метка claimed_at
    // видна всем инстансам (в отличие от блокировки строки, которая живёт
    // только до конца транзакции).
    @Test
    void claimedRecordIsNotTakenByAnotherRelay() {
        OutboxMessage message = record("event-claimed", null);

        outboxMessageRepository.claim(List.of(message.getId()));

        List<OutboxMessage> batch = outboxMessageRepository.findPendingBatch(10, CLAIM_TIMEOUT_SECONDS);
        Assertions.assertTrue(batch.stream().noneMatch(m -> m.getId().equals(message.getId())),
                "Захваченная запись не должна попадать в батч другого релея");
        Assertions.assertTrue(hasClaim(message.getId()), "Захват должен быть виден в данных");
    }

    // Протухший захват (релей упал и не освободил запись) запись снова
    // берётся в работу — иначе событие ждало бы вечно.
    @Test
    void expiredClaimIsTakenAgain() {
        OutboxMessage message = record("event-stale", null);
        jdbcTemplate.update("update outbox_messages set claimed_at = now() - interval '1 hour' where id = ?",
                message.getId());

        List<OutboxMessage> batch = outboxMessageRepository.findPendingBatch(10, CLAIM_TIMEOUT_SECONDS);

        Assertions.assertTrue(batch.stream().anyMatch(m -> m.getId().equals(message.getId())),
                "Протухший захват должен освобождать запись");
    }

    // Отметка «отправлено»: sent_at проставляется, захват снимается.
    @Test
    void markSentSetsSentAtAndClearsClaim() {
        OutboxMessage message = record("event-marked", null);
        outboxMessageRepository.claim(List.of(message.getId()));

        outboxMessageRepository.markSent(message.getId());

        Assertions.assertNotNull(outboxMessageRepository.findById(message.getId()).orElseThrow().getSentAt(),
                "Запись должна считаться отправленной");
        Assertions.assertFalse(hasClaim(message.getId()), "Захват должен быть снят");
    }

    // Повторная отметка уже отправленной записи ничего не меняет: команда
    // идемпотентна (условие sent_at is null).
    @Test
    void markSentIsIdempotent() {
        OutboxMessage message = record("event-twice", null);
        outboxMessageRepository.markSent(message.getId());
        LocalDateTime firstSentAt = outboxMessageRepository.findById(message.getId()).orElseThrow().getSentAt();

        outboxMessageRepository.markSent(message.getId());

        Assertions.assertEquals(firstSentAt,
                outboxMessageRepository.findById(message.getId()).orElseThrow().getSentAt(),
                "Повторная отметка не должна менять время отправки");
    }

    // Освобождение захвата после неудачной отправки: запись снова попадёт
    // в батч ближайшего прохода, не дожидаясь таймаута захвата.
    @Test
    void releaseClaimMakesRecordAvailableAgain() {
        OutboxMessage message = record("event-released", null);
        outboxMessageRepository.claim(List.of(message.getId()));

        outboxMessageRepository.releaseClaim(message.getId());

        Assertions.assertFalse(hasClaim(message.getId()), "Захват должен быть снят");
        List<OutboxMessage> batch = outboxMessageRepository.findPendingBatch(10, CLAIM_TIMEOUT_SECONDS);
        Assertions.assertTrue(batch.stream().anyMatch(m -> m.getId().equals(message.getId())),
                "Освобождённая запись должна снова попасть в батч");
    }

    // Уборка: давно отправленные записи удаляются, свежие отправленные и
    // неотправленные — остаются (неотправленную удалять нельзя: событие
    // ещё должно уйти в Kafka).
    @Test
    void deleteSentOlderThanWeekRemovesOnlyOldSentRecords() {
        record("event-old", LocalDateTime.now().minusDays(8));
        record("event-fresh", LocalDateTime.now());
        record("event-pending", null);

        int removed = outboxMessageRepository.deleteSentOlderThanWeek();

        Assertions.assertEquals(1, removed);
        Assertions.assertEquals(0, countRows("event-old"), "Запись старше недели должна удалиться");
        Assertions.assertEquals(1, countRows("event-fresh"), "Свежая отправленная запись должна остаться");
        Assertions.assertEquals(1, countRows("event-pending"), "Неотправленная запись должна остаться");
    }
}
