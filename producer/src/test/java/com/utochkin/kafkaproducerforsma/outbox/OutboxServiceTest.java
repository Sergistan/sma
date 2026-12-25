package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты записи событий в outbox: репозиторий подменён моком.
 * <p>
 * Проверяется главное — событие получает UUID eventId (по нему consumer
 * дедупит повторы доставки), а в payload попадает сериализованное событие
 * вместе с этим eventId. Правило «только внутри транзакции»
 * (Propagation.MANDATORY) проверяется интеграционным тестом: оно живёт
 * в прокси Spring, а в юнит-тесте сервис создаётся вручную и прокси нет.
 * <p>
 * Гарантия класса: каждое событие получает уникальный eventId, который
 * попадает и в запись outbox, и в payload.
 */
@ExtendWith(MockitoExtension.class)
class OutboxServiceTest {

    private static final String TOPIC = "topic-notification-user";

    @Mock
    private OutboxMessageRepository outboxMessageRepository;

    // Настоящий Jackson с JSR-310: сериализация та же, что и в проде.
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    // Сломанный Jackson: нужен, чтобы довести сериализацию до ошибки —
    // на живом ObjectMapper такое событие не воспроизвести.
    @Mock
    private ObjectMapper brokenObjectMapper;

    private OutboxService outboxService;

    // Сервис с настоящим ObjectMapper: сериализация события в payload такая
    // же, как в проде, а запись в БД подменена моком.
    @BeforeEach
    void setUp() {
        outboxService = new OutboxService(outboxMessageRepository, objectMapper);
    }

    // Событие о созданном посте: эталонные данные для проверки payload.
    private PostCreatedOrChangeEvent event() {
        return PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .createdAt(LocalDateTime.of(2024, 1, 1, 10, 0))
                .authorName("Sergey")
                .build();
    }

    // Событие сохраняется с топиком, ключом (id автора) и payload'ом, в
    // котором есть eventId: без него consumer не отличит повтор доставки
    // от нового поста.
    @Test
    void appendStoresEventWithGeneratedEventId() {
        PostCreatedOrChangeEvent event = event();

        outboxService.append(TOPIC, 7L, event);

        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);
        verify(outboxMessageRepository).save(captor.capture());
        OutboxMessage saved = captor.getValue();

        Assertions.assertEquals(TOPIC, saved.getTopic());
        Assertions.assertEquals(7L, saved.getMessageKey());
        Assertions.assertNotNull(saved.getEventId(), "EventId должен назначаться сервером");
        Assertions.assertNotNull(event.getEventId(), "EventId проставляется в само событие");
        Assertions.assertEquals(event.getEventId(), saved.getEventId());
        Assertions.assertTrue(saved.getPayload().contains(saved.getEventId()),
                "EventId должен попасть в payload");
        Assertions.assertTrue(saved.getPayload().contains("Новое описание"));
    }

    // Уникальный eventId (UUID) для каждого события: два поста не должны
    // получить один и тот же ключ дедупликации.
    @Test
    void appendGeneratesUniqueEventIdForEveryEvent() {
        PostCreatedOrChangeEvent first = event();
        PostCreatedOrChangeEvent second = event();

        outboxService.append(TOPIC, 7L, first);
        outboxService.append(TOPIC, 7L, second);

        Assertions.assertNotEquals(first.getEventId(), second.getEventId());
    }

    // Сериализация не удалась: событие не пишется в outbox, а вызывающий
    // получает IllegalStateException с исходной причиной — по ней видно,
    // что именно сломалось в Jackson.
    @Test
    void appendThrowsIllegalStateWhenEventCannotBeSerialized() throws Exception {
        when(brokenObjectMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("broken") {});
        OutboxService service = new OutboxService(outboxMessageRepository, brokenObjectMapper);

        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
                () -> service.append(TOPIC, 7L, event()));

        Assertions.assertEquals("Не удалось сериализовать событие о созданном/изменённом посте", exception.getMessage());
        Assertions.assertInstanceOf(JsonProcessingException.class, exception.getCause());
        Assertions.assertEquals("broken", exception.getCause().getMessage());

        // Поломанное событие в outbox не попадает: иначе релей отправил бы
        // мусор брокеру.
        verify(outboxMessageRepository, never()).save(any());
    }
}
