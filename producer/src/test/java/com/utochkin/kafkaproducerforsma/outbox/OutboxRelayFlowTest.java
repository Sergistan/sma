package com.utochkin.kafkaproducerforsma.outbox;

import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.utils.BaseSpringTestFull;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Интеграционный тест полного цикла outbox: createPost пишет событие в
 * outbox-таблицу той же транзакцией; релей (KafkaOutboxRelay.dispatchPending,
 * вызываемый вручную, как это делает @Scheduled) отправляет его в Kafka и
 * помечает sentAt. Проверяется на настоящей БД и Kafka (testcontainers).
 */
public class OutboxRelayFlowTest extends BaseSpringTestFull {

    // Уникальное имя, чтобы не конфликтовать с сидами и другими тестами.
    private static final String NAME = "OutboxSergey";
    private static final String TOPIC = "topic-notification-user";

    @Autowired
    private AuthService authService;
    @Autowired
    private PostService postService;
    @Autowired
    private OutboxMessageRepository outboxMessageRepository;
    @Autowired
    private KafkaOutboxRelay relay;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    // Пост без картинки: событие пишется в outbox, затем релей доставляет
    // его в Kafka с тем же eventId, а запись помечается отправленной.
    @Test
    void createPostThenRelayDeliversEventToKafka() {
        authenticateAs(NAME);
        RegisterRequest userDto = RegisterRequest.builder()
                .name(NAME)
                .password("111")
                .email("outbox.sergey@example.com")
                .build();
        Long userId = authService.register(userDto).getId();

        PostRequest postDto = PostRequest.builder()
                .description("outbox description")
                .message("outbox message")
                .build();
        PostResponse saved = postService.createPost(postDto, null);

        // Событие ждёт отправки: unsent, с eventId и payload.
        Optional<OutboxMessage> pending = outboxMessageRepository.findAll().stream()
                .filter(m -> m.getSentAt() == null)
                .findFirst();
        Assertions.assertTrue(pending.isPresent(), "outbox must contain an unsent event");
        OutboxMessage message = pending.get();
        Assertions.assertNotNull(message.getEventId());
        Assertions.assertEquals(TOPIC, message.getTopic());
        Assertions.assertEquals(userId, message.getMessageKey());
        Assertions.assertTrue(message.getPayload().contains("outbox description"));
        Assertions.assertTrue(message.getPayload().contains(message.getEventId()));

        // Релей доставляет запись в Kafka и помечает её отправленной.
        relay.dispatchPending();

        Optional<OutboxMessage> sent = outboxMessageRepository.findById(message.getId());
        Assertions.assertTrue(sent.isPresent());
        Assertions.assertNotNull(sent.get().getSentAt(), "relay must mark the record as sent");

        // В топике могут оказаться записи других тестов того же прогона —
        // ищем именно свою, по eventId.
        ConsumerRecord<Long, String> record = awaitRecordByEventId(TOPIC, message.getEventId());
        Assertions.assertEquals(userId, record.key());
        Assertions.assertTrue(record.value().contains(message.getEventId()));
        Assertions.assertTrue(record.value().contains("outbox description"));
    }

    // Poll-читает топик до 10 секунд и возвращает запись, содержащую eventId.
    // getSingleRecord не подходит: он требует, чтобы в топике была ровно
    // одна запись, и падает, если туда успела попасть чужая.
    private ConsumerRecord<Long, String> awaitRecordByEventId(String topic, String eventId) {
        kafkaConsumer.subscribe(List.of(topic));
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<Long, String> record : kafkaConsumer.poll(Duration.ofSeconds(1))) {
                if (record.value().contains(eventId)) {
                    return record;
                }
            }
        }
        throw new AssertionError("record с eventId " + eventId + " не найден в топике " + topic);
    }

    // Чистим за собой: пост, юзера и все outbox-записи теста.
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from outbox_messages");
        jdbcTemplate.update("delete from posts where user_id in (select id from users where name = ?)", NAME);
        jdbcTemplate.update("delete from followers where user_id in (select id from users where name = ?) or follower_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from friend_requests where user_id in (select id from users where name = ?) or friend_request_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from friends where user_id in (select id from users where name = ?) or friend_id in (select id from users where name = ?)", NAME, NAME);
        jdbcTemplate.update("delete from users where name = ?", NAME);
        SecurityContextHolder.clearContext();
    }

    // Подменяет текущего пользователя в SecurityContext (как JwtTokenFilter).
    private void authenticateAs(String name) {
        Authentication authentication = Mockito.mock(Authentication.class);
        Mockito.doReturn(name).when(authentication).getName();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
