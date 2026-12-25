package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.DeliveryStatus;
import com.utochkin.kafkaconsumerforsma.models.NotificationDelivery;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Юнит-тесты запросов репозитория строк доставки на настоящем postgres.
 * <p>
 * insertIgnore — нативный INSERT ... ON CONFLICT DO NOTHING, и deleteSentOlderThan
 * — нативный DELETE: моками их не проверить, нужна настоящая БД.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class NotificationDeliveryRepositoryTest {

    private static final String EVENT_ID = "event-1";
    private static final String RECIPIENT = "dzaga73i98@gmail.com";

    @Autowired
    private NotificationDeliveryRepository deliveryRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TransactionTemplate transactionTemplate;

    // Сколько строк по событию лежит в БД физически.
    private int countRows(String eventId) {
        // COUNT(*) всегда отдаёт одно число, поэтому null-ветку проверять не нужно:
        // если строк нет, queryForObject сам бросит исключение, а не вернёт пустое значение.
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from notification_deliveries where event_id = ?", Integer.class, eventId);
        return Objects.requireNonNull(count, "Счётчик строк доставки не может быть null");
    }

    // Новая строка создаётся и сразу помечается PENDING: письмо ещё не ушло.
    @Test
    void insertIgnoreCreatesPendingRow() {
        int inserted = deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT);

        Assertions.assertEquals(1, inserted);
        Assertions.assertEquals(1, countRows(EVENT_ID));
        List<NotificationDelivery> pending = deliveryRepository
                .findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING);
        Assertions.assertEquals(1, pending.size());
        Assertions.assertEquals(RECIPIENT, pending.get(0).getId().getRecipient());
        Assertions.assertEquals(EVENT_ID, pending.get(0).getId().getEventId());
        Assertions.assertNotNull(pending.get(0).getCreatedAt());
        Assertions.assertNull(pending.get(0).getSentAt());
    }

    // Повторное создание той же пары (событие, адресат): 0 и никаких
    // исключений — это и есть контракт дедупликации.
    @Test
    void insertIgnoreReturnsZeroForSameEventAndRecipient() {
        deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT);

        int inserted = deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT);

        Assertions.assertEquals(0, inserted);
        Assertions.assertEquals(1, countRows(EVENT_ID), "Второй строки быть не должно");
    }

    // Другой адресат того же события — другая строка: подписчику письма
    // шли независимо друг от друга.
    @Test
    void insertIgnoreCreatesRowForAnotherRecipient() {
        deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT);

        int inserted = deliveryRepository.insertIgnore(EVENT_ID, "alina@example.com");

        Assertions.assertEquals(1, inserted);
        Assertions.assertEquals(2, countRows(EVENT_ID));
    }

    // Событие, которого ещё не было, не имеет строк: по этому признаку
    // сервис понимает, что событие обрабатывается впервые.
    @Test
    void countByEventIdIsZeroForUnknownEvent() {
        Assertions.assertEquals(0, deliveryRepository.countByEventId("never-seen"));
    }

    // Конкурентные вставки одной пары (событие, адресат): ровно одна
    // побеждает, вторая видит конфликт и не создаёт дубль. Это главное
    // свойство ON CONFLICT DO NOTHING.
    //
    // Режим NOT_SUPPORTED: тестовая транзакция откатила бы всё в конце и
    // держала бы одно соединение на всех потоков — гонки бы не было.
    // Каждый поток здесь работает в СОБСТВЕННОЙ транзакции: транзакцию даёт
    // шаблон (как в сервисе рассылки), потому что у репозитория её больше
    // нет — метод insertIgnore требует пишущей транзакции от вызывающего.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void insertIgnoreIsAtomicUnderConcurrentInserts() throws Exception {
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                // Своя транзакция на поток: писать в БД без неё нельзя.
                // execute возвращает Integer — колбэк отдаёт int, поэтому
                // null невозможен, но распаковку делаем явно.
                return Objects.requireNonNull(
                        transactionTemplate.execute(status -> deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT)),
                        "Вставка строки доставки вернула null");
            }));
        }
        start.countDown();

        int winners = 0;
        for (Future<Integer> future : futures) {
            winners += future.get();
        }
        executor.shutdown();

        Assertions.assertEquals(1, winners, "Ровно одна вставка должна выиграть");
        Assertions.assertEquals(1, countRows(EVENT_ID));
    }

    // Отметка «доставлено» меняет статус и время отправки.
    @Test
    void markStatusSetsSentAndTimestamp() {
        deliveryRepository.insertIgnore(EVENT_ID, RECIPIENT);
        LocalDateTime sentAt = LocalDateTime.now();

        int updated = deliveryRepository.markStatus(EVENT_ID, RECIPIENT, DeliveryStatus.SENT, sentAt);

        Assertions.assertEquals(1, updated);
        List<NotificationDelivery> sent = deliveryRepository
                .findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.SENT);
        Assertions.assertEquals(1, sent.size());
        Assertions.assertNotNull(sent.get(0).getSentAt());
        Assertions.assertEquals(0, deliveryRepository
                .findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING).size());
    }

    // Уборка: доставленные строки старше отсечки удаляются, свежие и
    // недоставленные — остаются (недоставленную удалять нельзя: это
    // очередь повторной доставки).
    @Test
    void deleteSentOlderThanRemovesOnlyOldSentRows() {
        deliveryRepository.insertIgnore("event-old", RECIPIENT);
        deliveryRepository.insertIgnore("event-fresh", RECIPIENT);
        deliveryRepository.insertIgnore("event-pending", RECIPIENT);
        jdbcTemplate.update("update notification_deliveries set status = 'SENT', sent_at = now() where event_id = ?",
                "event-old");
        jdbcTemplate.update("update notification_deliveries set status = 'SENT', sent_at = now() where event_id = ?",
                "event-fresh");
        jdbcTemplate.update("update notification_deliveries set created_at = now() - interval '8 days' where event_id = ?",
                "event-old");

        int removed = deliveryRepository.deleteSentOlderThan(LocalDateTime.now().minusDays(7));

        Assertions.assertEquals(1, removed);
        Assertions.assertEquals(0, countRows("event-old"), "Старая доставленная строка должна удалиться");
        Assertions.assertEquals(1, countRows("event-fresh"), "Свежая доставленная строка должна остаться");
        Assertions.assertEquals(1, countRows("event-pending"), "Недоставленная строка должна остаться");
    }
}
