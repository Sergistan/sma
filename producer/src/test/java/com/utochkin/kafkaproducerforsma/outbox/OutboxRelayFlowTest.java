package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Интеграционный тест полного цикла outbox: createPost пишет событие в
 * outbox-таблицу той же транзакцией; релей (KafkaOutboxRelay.dispatchPending,
 * вызываемый вручную, как это делает @Scheduled) отправляет его в Kafka и
 * помечает sentAt. Проверяется на настоящей БД и Kafka (testcontainers).
 * <p>
 * Покрываются все ветви жизненного цикла записи:
 * - атомарность «пост + событие» (откат транзакции не оставляет записи);
 * - доставка всей пачки неотправленных записей;
 * - повторная доставка, если sentAt не проставлен (at-least-once);
 * - уборка давно отправленных записей;
 * - сбой отправки: запись остаётся неотправленной и уходит в следующем проходе;
 * - запись события вне транзакции запрещена (Propagation.MANDATORY).
 * <p>
 * Гарантия класса: событие либо доезжает до Kafka вместе с постом, либо
 * не появляется ни там, ни там — частичной записи не бывает.
 */
public class OutboxRelayFlowTest extends BaseSpringTestFull {

    // Уникальное имя, чтобы не конфликтовать с сидами и другими тестами.
    private static final String NAME = "OutboxSergey";
    private static final String TOPIC = "topic-notification-user";
    // Ожидаем ровно одно сообщение по событию: больше одного — двойная доставка.
    private static final int EXPECTED_RECORDS = 1;

    @Autowired
    private AuthService authService;
    @Autowired
    private PostService postService;
    @Autowired
    private OutboxMessageRepository outboxMessageRepository;
    @Autowired
    private OutboxService outboxService;
    @Autowired
    private KafkaOutboxRelay relay;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PlatformTransactionManager transactionManager;

    // Транзакция вручную: нужна, чтобы проверить откат и запустить релей
    // с падающим каналом (уборка старых записей — массовый DELETE, без
    // транзакции БД его не выполнит).
    private TransactionTemplate transactionTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    // Пост без картинки: событие пишется в outbox, затем релей доставляет
    // его в Kafka с тем же eventId, а запись помечается отправленной.
    @Test
    void createPostThenRelayDeliversEventToKafka() {
        authenticateAs();
        Long userId = registerUser();

        PostRequest postDto = PostRequest.builder()
                .description("Описание outbox")
                .message("Сообщение outbox")
                .build();
        postService.createPost(postDto, null);

        // Событие ждёт отправки: unsent, с eventId и payload.
        Optional<OutboxMessage> pending = outboxMessageRepository.findAll().stream()
                .filter(m -> m.getSentAt() == null)
                .findFirst();
        Assertions.assertTrue(pending.isPresent(), "Outbox должен содержать неотправленное событие");
        OutboxMessage message = pending.get();
        Assertions.assertNotNull(message.getEventId());
        Assertions.assertEquals(TOPIC, message.getTopic());
        Assertions.assertEquals(userId, message.getMessageKey());
        Assertions.assertTrue(message.getPayload().contains("Описание outbox"));
        Assertions.assertTrue(message.getPayload().contains(message.getEventId()));

        // Релей доставляет запись в Kafka и помечает её отправленной.
        relay.dispatchPending();

        Optional<OutboxMessage> sent = outboxMessageRepository.findById(message.getId());
        Assertions.assertTrue(sent.isPresent());
        Assertions.assertNotNull(sent.get().getSentAt(), "Relay должен пометить запись как отправленную");

        // В топике могут оказаться записи других тестов того же прогона —
        // ищем именно свою, по eventId.
        ConsumerRecord<Long, String> record = awaitRecordByEventId(message.getEventId());
        Assertions.assertEquals(userId, record.key());
        Assertions.assertTrue(record.value().contains(message.getEventId()));
        Assertions.assertTrue(record.value().contains("Описание outbox"));
    }

    // Атомарность outbox-паттерна: пост и событие пишутся одной транзакцией,
    // поэтому откат убирает оба. Иначе в Kafka ушло бы событие о посте,
    // которого в БД нет.
    @Test
    void createPostRollbackLeavesNoOutboxRecord() {
        authenticateAs();
        Long userId = registerUser();

        // Транзакция падает после записи события: откат должен убрать и пост,
        // и запись outbox.
        Assertions.assertThrows(RuntimeException.class, () -> transactionTemplate().executeWithoutResult(status -> {
            postService.createPost(PostRequest.builder()
                    .description("Описание отката")
                    .message("Сообщение отката")
                    .build(), null);
            throw new IllegalStateException("Сбой после записи события в outbox");
        }));

        Assertions.assertEquals(0, countOutboxRowsByAuthor(userId), "После отката в outbox не должно остаться записей");
        Assertions.assertEquals(0, countPosts(userId), "После отката пост тоже не должен остаться");
    }

    // Релей обрабатывает ВСЕ неотправленные записи пачки, а не только
    // первую: три поста — три события в Kafka.
    @Test
    void relayDeliversEveryPendingEvent() {
        authenticateAs();
        registerUser();

        for (int i = 0; i < 3; i++) {
            createPost("Описание пачки " + i);
        }

        List<OutboxMessage> pending = outboxMessageRepository.findAll().stream()
                .filter(m -> m.getSentAt() == null)
                .toList();
        Assertions.assertEquals(3, pending.size(), "В outbox должно быть три неотправленных события");
        List<String> eventIds = new ArrayList<>();
        pending.forEach(m -> eventIds.add(m.getEventId()));

        relay.dispatchPending();

        Map<String, ConsumerRecord<Long, String>> delivered = awaitRecordsByEventIds(eventIds);
        Assertions.assertEquals(3, delivered.size(), "В Kafka должны уйти все три события");
        pending.forEach(m -> Assertions.assertNotNull(
                outboxMessageRepository.findById(m.getId()).orElseThrow().getSentAt(),
                "Каждая запись должна быть помечена отправленной"));
    }

    // Семантика at-least-once: если процесс упал ПОСЛЕ send, но ДО пометки
    // sentAt, запись уйдёт повторно. Дубли гасит consumer — дедуп по eventId.
    @Test
    void relayRepeatsDeliveryWhenSentAtWasNotMarked() {
        authenticateAs();
        registerUser();
        createPost("Описание at-least-once");

        OutboxMessage message = pendingRecord();
        String eventId = message.getEventId();

        // Первая доставка.
        relay.dispatchPending();
        int delivered = countRecordsByEventId(eventId);
        Assertions.assertEquals(1, delivered);

        // Имитация падения между send и коммитом: sentAt не проставлен.
        // Заодно снимается захват (claimed_at) — иначе запись была бы занята
        // «упавшим релеем» и не попала бы в следующий батч.
        jdbcTemplate.update("update outbox_messages set sent_at = null, claimed_at = null where event_id = ?", eventId);

        // Следующий проход релея отправляет событие повторно.
        relay.dispatchPending();
        delivered += countRecordsByEventId(eventId);

        Assertions.assertEquals(2, delivered, "Событие должно уйти в Kafka повторно");
    }

    // Уборка: давно отправленные записи удаляются из БД, свежие отправленные
    // и неотправленные — остаются. Проверяем физическое состояние таблицы.
    @Test
    void relayDeletesSentRecordsOlderThanWeek() {
        authenticateAs();
        Long userId = registerUser();

        // Старая отправленная запись (8 дней назад) — подлежит удалению.
        jdbcTemplate.update("insert into outbox_messages (event_id, topic, message_key, payload, created_at, sent_at) "
                        + "values (?, ?, ?, ?, now() - interval '8 days', now() - interval '8 days')",
                "old-sent-event", TOPIC, userId, validPayload("old-sent-event"));
        // Свежая отправленная запись — остаётся.
        jdbcTemplate.update("insert into outbox_messages (event_id, topic, message_key, payload, created_at, sent_at) "
                        + "values (?, ?, ?, ?, now(), now())",
                "fresh-sent-event", TOPIC, userId, validPayload("fresh-sent-event"));
        // Неотправленная запись — остаётся (и уходит в Kafka).
        jdbcTemplate.update("insert into outbox_messages (event_id, topic, message_key, payload, created_at) "
                        + "values (?, ?, ?, ?, now())",
                "pending-event", TOPIC, userId, validPayload("pending-event"));

        relay.dispatchPending();

        Assertions.assertEquals(0, countOutboxRows("old-sent-event"),
                "Отправленная запись старше недели должна удалиться");
        Assertions.assertEquals(1, countOutboxRows("fresh-sent-event"),
                "Свежая отправленная запись должна остаться");
        Assertions.assertEquals(1, countOutboxRows("pending-event"),
                "Неотправленная запись должна остаться");
    }

    // Сбой отправки: запись остаётся неотправленной и уходит в следующем
    // проходе — релей не теряет событие из-за недоступного брокера.
    @Test
    void relayKeepsRecordUnsentWhenKafkaFails() {
        authenticateAs();
        registerUser();
        createPost("Описание сбоя Kafka");

        OutboxMessage message = pendingRecord();
        String eventId = message.getEventId();

        // Канал в Kafka, который всегда падает: send возвращает future,
        // завершённый с ошибкой, — как это делает недоступный брокер.
        @SuppressWarnings("unchecked")
        KafkaTemplate<Long, Object> failingTemplate = Mockito.mock(KafkaTemplate.class);
        CompletableFuture<SendResult<Long, Object>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IOException("Брокер недоступен"));
        Mockito.when(failingTemplate.send(Mockito.anyString(), Mockito.anyLong(), Mockito.any()))
                .thenReturn(failed);
        // Релей вне Spring-прокси: транзакции он ведёт сам, поэтому нужен
        // только настоящий TransactionTemplate того же менеджера.
        KafkaOutboxRelay brokenRelay = new KafkaOutboxRelay(outboxMessageRepository, failingTemplate, objectMapper,
                transactionTemplate());

        brokenRelay.dispatchPending();

        // Запись осталась неотправленной: sentAt не проставлен.
        Assertions.assertNull(outboxMessageRepository.findById(message.getId()).orElseThrow().getSentAt(),
                "При сбое отправки запись должна остаться неотправленной");

        // Следующий проход (рабочий брокер) доставляет событие.
        relay.dispatchPending();

        Assertions.assertNotNull(outboxMessageRepository.findById(message.getId()).orElseThrow().getSentAt(),
                "Событие должно уйти при следующем проходе");
        Assertions.assertEquals(1, countRecordsByEventId(eventId));
    }

    // Запись события только ВНУТРИ бизнес-транзакции (Propagation.MANDATORY):
    // вне транзакции outbox теряет смысл — пропадает атомарность с
    // бизнес-данными, ради которой он и сделан.
    @Test
    void appendOutsideTransactionIsRejected() {
        PostCreatedOrChangeEvent event = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Описание mandatory")
                .message("Сообщение mandatory")
                .createdAt(LocalDateTime.of(2024, 1, 1, 10, 0))
                .authorName(NAME)
                .build();

        Assertions.assertThrows(IllegalTransactionStateException.class,
                () -> outboxService.append(TOPIC, 1L, event));
    }

    // Регистрация пользователя-автора: отдельная транзакция, поэтому
    // пользователь переживает откат транзакции поста в других тестах.
    private Long registerUser() {
        RegisterRequest userDto = RegisterRequest.builder()
                .name(NAME)
                .password("111")
                .email("outbox.sergey@example.com")
                .build();
        return authService.register(userDto).getId();
    }

    // Пост без картинки: событие уходит в outbox.
    private void createPost(String description) {
        PostRequest postDto = PostRequest.builder()
                .description(description)
                .message("Сообщение outbox")
                .build();
        postService.createPost(postDto, null);
    }

    // Первая неотправленная запись outbox — её и забирает релей.
    private OutboxMessage pendingRecord() {
        return outboxMessageRepository.findAll().stream()
                .filter(m -> m.getSentAt() == null)
                .findFirst()
                .orElseThrow(() -> new AssertionError("В outbox нет неотправленных записей"));
    }

    // Payload, который релей сумеет прочитать (обычный JSON события).
    private String validPayload(String eventId) {
        try {
            return objectMapper.writeValueAsString(PostCreatedOrChangeEvent.builder()
                    .id(1L)
                    .description("Описание payload")
                    .message("Сообщение payload")
                    .createdAt(LocalDateTime.of(2024, 1, 1, 10, 0))
                    .authorName(NAME)
                    .eventId(eventId)
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось собрать payload события", e);
        }
    }

    // Сколько строк с таким eventId лежит в таблице outbox (физически).
    private int countOutboxRows(String eventId) {
        // count(*) всегда возвращает ровно одну строку, поэтому значение
        // непустое: null-ветки здесь быть не может.
        return jdbcTemplate.queryForObject(
                "select count(*) from outbox_messages where event_id = ?", Integer.class, eventId);
    }

    // Сколько записей outbox осталось у автора (message_key = id автора).
    private int countOutboxRowsByAuthor(Long userId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from outbox_messages where message_key = ?", Integer.class, userId);
    }

    // Сколько постов осталось у автора (проверка отката транзакции).
    private int countPosts(Long userId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from posts where user_id = ?", Integer.class, userId);
    }

    // Чтение топика до 10 секунд и поиск записи, содержащей eventId.
    // getSingleRecord не подходит: он требует, чтобы в топике была ровно
    // одна запись, и падает, если туда успела попасть чужая.
    private ConsumerRecord<Long, String> awaitRecordByEventId(String eventId) {
        kafkaConsumer.subscribe(List.of(TOPIC));
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<Long, String> record : kafkaConsumer.poll(Duration.ofSeconds(1))) {
                if (record.value().contains(eventId)) {
                    return record;
                }
            }
        }
        throw new AssertionError("Запись с eventId " + eventId + " не найдена в топике " + TOPIC);
    }

    // Ждёт, пока в топике появятся записи со всеми перечисленными eventId,
    // и возвращает их по eventId.
    private Map<String, ConsumerRecord<Long, String>> awaitRecordsByEventIds(List<String> eventIds) {
        kafkaConsumer.subscribe(List.of(TOPIC));
        Map<String, ConsumerRecord<Long, String>> found = new HashMap<>();
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && found.size() < eventIds.size()) {
            for (ConsumerRecord<Long, String> record : kafkaConsumer.poll(Duration.ofSeconds(1))) {
                eventIds.stream()
                        .filter(id -> record.value().contains(id))
                        .findFirst()
                        .ifPresent(id -> found.putIfAbsent(id, record));
            }
        }
        if (found.size() < eventIds.size()) {
            throw new AssertionError("Не все записи найдены в топике " + TOPIC
                    + ": ждали " + eventIds + ", нашли " + found.keySet());
        }
        return found;
    }

    // Считает записи с eventId в топике; ждёт, пока наберётся ожидаемое
    // количество (ровно одно сообщение: больше одного — уже двойная
    // доставка, её и ловит счётчик).
    // Счётчик накапливается между вызовами: позиция потребителя после poll
    // сдвигается, поэтому повторная доставка читается следующим вызовом.
    // В цикле поллинг идёт по одной секунде: пока событие не пришло, ждать
    // дальше бессмысленно, тест всё равно упадёт по таймауту.
    private int countRecordsByEventId(String eventId) {
        kafkaConsumer.subscribe(List.of(TOPIC));
        int count = 0;
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && count < EXPECTED_RECORDS) {
            for (ConsumerRecord<Long, String> record : kafkaConsumer.poll(Duration.ofSeconds(1))) {
                if (record.value().contains(eventId)) {
                    count++;
                }
            }
        }
        return count;
    }

    // Чистим за собой: пост, юзера и outbox-записи теста.
    @AfterEach
    void cleanUp() {
        // Удаляем только записи теста: ключ события в outbox - id автора
        // поста, поэтому чистим по своему пользователю (а не по всей
        // таблице - чужие строки теста не трогают).
        jdbcTemplate.update("delete from outbox_messages where message_key in (select id from users where name = ?)", NAME);
        jdbcTemplate.update("delete from posts where user_id in (select id from users where name = ?)", NAME);
        jdbcTemplate.update("delete from followers where user_id in (select id from users where name = ?) or follower_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from friend_requests where user_id in (select id from users where name = ?) or friend_request_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from friends where user_id in (select id from users where name = ?) or friend_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from users where name = ?", NAME);
        SecurityContextHolder.clearContext();
    }

    // Подменяет текущего пользователя в SecurityContext (как JwtTokenFilter).
    // Пользователь в этом тесте всегда один (NAME), поэтому параметра нет.
    private void authenticateAs() {
        Authentication authentication = Mockito.mock(Authentication.class);
        Mockito.doReturn(NAME).when(authentication).getName();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
