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
 *
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 *
 * Два запроса работают на сыром SQL, поэтому моками их не проверить:
 * lockPendingBatch (FOR UPDATE SKIP LOCKED) и deleteSentOlderThanWeek
 * (удаление по возрасту sent_at) — оба на настоящей БД.
 *
 * Гарантии: батч релея содержит только неотправленные записи и в порядке
 * доставки, а уборка удаляет лишь давно отправленные — неотправленное
 * событие ещё должно уйти в Kafka.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OutboxMessageRepositoryTest {

    private static final String TOPIC = "topic-notification-user";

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
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from outbox_messages where event_id = ?", Integer.class, eventId);
        return count == null ? 0 : count;
    }

    // Батч релея — только неотправленные записи, по возрастанию id
    // (порядок доставки берётся по нему). Уже отправленные в батч не
    // попадают: они больше не нужны релею.
    @Test
    void lockPendingBatchReturnsOnlyUnsentRecordsInIdOrder() {
        OutboxMessage sent = record("event-sent", LocalDateTime.now());
        OutboxMessage first = record("event-first", null);
        OutboxMessage second = record("event-second", null);

        List<OutboxMessage> batch = outboxMessageRepository.lockPendingBatch(10);

        Assertions.assertEquals(List.of(first.getId(), second.getId()),
                batch.stream().map(OutboxMessage::getId).toList());
        Assertions.assertTrue(batch.stream().noneMatch(m -> m.getId().equals(sent.getId())),
                "Отправленные записи в батч попадать не должны");
    }

    // Батч ограничен по размеру (BATCH_SIZE релея): лишние записи ждут
    // следующего прохода, а не теряются.
    @Test
    void lockPendingBatchRespectsLimit() {
        record("event-1", null);
        record("event-2", null);
        record("event-3", null);

        List<OutboxMessage> batch = outboxMessageRepository.lockPendingBatch(2);

        Assertions.assertEquals(2, batch.size(), "Батч не должен превышать limit");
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
