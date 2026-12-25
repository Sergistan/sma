package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты релея outbox: репозиторий и KafkaTemplate подменены моками.
 * Проверяются ветки доставки — успех (sentAt ставится и сохраняется), сбой
 * send (запись остаётся unsent и уйдёт повторно), прерывание ожидания
 * подтверждения брокера, битый payload (помечается отправленным, чтобы не
 * блокировать очередь) и уборка старых записей.
 *
 * Гарантия класса: неотправленная запись не теряется и не помечается
 * отправленной, пока брокер её не принял.
 */
@ExtendWith(MockitoExtension.class)
class KafkaOutboxRelayTest {

    private static final String TOPIC = "notification-topic";

    @Mock
    private OutboxMessageRepository outboxMessageRepository;
    @Mock
    private KafkaTemplate<Long, Object> kafkaTemplate;

    // Реальный Jackson с JSR-310: сериализация/десериализация — та же,
    // что и в проде, мокать её бессмысленно.
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private KafkaOutboxRelay relay;

    // Релей с настоящим ObjectMapper и подменёнными репозиторием и Kafka:
    // сериализация события настоящая, а работа с БД и брокером — моки.
    @BeforeEach
    void setUp() {
        relay = new KafkaOutboxRelay(outboxMessageRepository, kafkaTemplate, objectMapper);
    }

    // Прод-код при InterruptedException выставляет флаг прерывания потока.
    // Флаг живёт дольше теста и ломает следующие тесты класса, поэтому
    // снимаем его после каждого теста..
    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    // Неотправленная запись outbox: ровно то, что релей берёт из
    // репозитория в работу на очередном проходе.
    private OutboxMessage pendingMessage(String payload) {
        return OutboxMessage.builder()
                .eventId("event-1")
                .topic(TOPIC)
                .messageKey(1L)
                .payload(payload)
                .createdAt(LocalDateTime.now())
                .build();
    }

    // Корректный payload события: релей читает его без ошибок и
    // публикует в Kafka как есть.
    private String validPayload() throws IOException {
        return objectMapper.writeValueAsString(PostCreatedEvent.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .createdAt(LocalDateTime.of(2024, 1, 1, 10, 0))
                .authorName("Sergey")
                .build());
    }

    // Успешная отправка: событие уходит в Kafka, запись помечается sentAt
    // и сохраняется.
    @Test
    void dispatchSendsPendingMessageAndMarksItSent() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.lockPendingBatch(100)).thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        Assertions.assertNotNull(message.getSentAt());
        verify(outboxMessageRepository, times(1)).save(message);
    }

    // Сбой send: запись остаётся unsent (sentAt null, save нет) — уйдёт
    // повторно в следующем проходе, семантика at-least-once.
    @Test
    void dispatchLeavesMessagePendingWhenKafkaSendFails() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.lockPendingBatch(100)).thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.failedFuture(new IOException("Брокер недоступен!")));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        Assertions.assertNull(message.getSentAt());
        verify(outboxMessageRepository, never()).save(message);
    }

    // Ожидание подтверждения брокера прервано: запись остаётся unsent
    // (sentAt null, save нет) и уйдёт повторно, а прод-код восстанавливает
    // флаг прерывания потока — иначе прерывание потерялось бы.
    @Test
    void dispatchLeavesMessagePendingWhenSendIsInterrupted() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        @SuppressWarnings("unchecked")
        CompletableFuture<SendResult<Long, Object>> future = mock(CompletableFuture.class);
        when(outboxMessageRepository.lockPendingBatch(100)).thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any())).thenReturn(future);
        when(future.get(anyLong(), any(TimeUnit.class))).thenThrow(new InterruptedException("Прервано"));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        Assertions.assertNull(message.getSentAt());
        verify(outboxMessageRepository, never()).save(message);

        // Флаг прерывания обязательно выставлен: тест-поток сам должен
        // узнать о прерывании (снимем его в @AfterEach).
        Assertions.assertTrue(Thread.currentThread().isInterrupted(),
                "Прод-код должен восстановить флаг прерывания потока");
    }

    // Битый payload не блокирует очередь: помечается отправленным, в Kafka
    // пустое событие не публикуется.
    @Test
    void dispatchSkipsUnreadablePayloadAndMarksItSent() {
        OutboxMessage message = pendingMessage("{not-json");
        when(outboxMessageRepository.lockPendingBatch(100)).thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);

        relay.dispatchPending();

        verify(kafkaTemplate, never()).send(anyString(), anyLong(), any());
        Assertions.assertNotNull(message.getSentAt());
        verify(outboxMessageRepository, times(1)).save(message);
    }

    // Уборка: давно отправленные записи удаляются, счётчик попадает в лог.
    @Test
    void dispatchCleansUpOldSentRecords() {
        when(outboxMessageRepository.lockPendingBatch(100)).thenReturn(List.of());
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(7);

        relay.dispatchPending();

        verify(outboxMessageRepository, times(1)).deleteSentOlderThanWeek();
        verify(kafkaTemplate, never()).send(anyString(), anyLong(), any());
    }
}
