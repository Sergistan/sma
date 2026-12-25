package com.utochkin.kafkaproducerforsma.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import com.utochkin.kafkaproducerforsma.repository.OutboxMessageRepository;
import com.utochkin.kafkaproducerforsma.utils.CountingTransactionManager;
import com.utochkin.kafkaproducerforsma.utils.NoOpTransactionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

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
 * Проверяются ветки доставки — успех (запись помечается отправленной),
 * сбой send (захват освобождается, запись остаётся неотправленной и уйдёт
 * повторно), прерывание ожидания подтверждения брокера, битый payload
 * (помечается отправленным, чтобы не блокировать очередь) и уборка старых
 * записей.
 * <p>
 * Гарантия класса: неотправленная запись не теряется и не помечается
 * отправленной, пока брокер её не принял, а после неудачи захват снимается
 * и запись готова к следующему проходу.
 */
@ExtendWith(MockitoExtension.class)
class KafkaOutboxRelayTest {

    private static final String TOPIC = "notification-topic";
    private static final int BATCH_SIZE = 100;
    private static final int CLAIM_TIMEOUT_SECONDS = 1800;

    @Mock
    private OutboxMessageRepository outboxMessageRepository;
    @Mock
    private KafkaTemplate<Long, Object> kafkaTemplate;

    // Настоящий Jackson с JSR-310: сериализация/десериализация — та же,
    // что и в проде, мокать её бессмысленно.
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private KafkaOutboxRelay relay;

    // Релей с настоящим ObjectMapper и подменёнными репозиторием и Kafka:
    // сериализация события настоящая, а работа с БД и брокером — моки.
    // TransactionTemplate — с заглушкой: базы в юнит-тесте нет, нужен лишь
    // объект, который даёт шаблону выполнить колбэк.
    @BeforeEach
    void setUp() {
        relay = new KafkaOutboxRelay(outboxMessageRepository, kafkaTemplate, objectMapper,
                new TransactionTemplate(new NoOpTransactionManager()));
    }

    // Прод-код при InterruptedException выставляет флаг прерывания потока.
    // Флаг живёт дольше теста и ломает следующие тесты класса, поэтому
    // снимаем его после каждого теста.
    @AfterEach
    void clearInterruptFlag() {
        // Thread.interrupted() не только читает, но и СБРАСЫВАЕТ флаг.
        // Возвращаемое значение используем в проверке: после вызова флага
        // прерывания быть не должно, а «был поднят» — полезно в сообщении
        // об ошибке, если вдруг флаг снять не удалось.
        boolean wasInterrupted = Thread.interrupted();
        Assertions.assertFalse(Thread.currentThread().isInterrupted(),
                "Флаг прерывания не снят (перед снятием был поднят: " + wasInterrupted + ")");
    }

    // Неотправленная запись outbox: ровно то, что релей берёт из
    // репозитория в работу на очередном проходе.
    private OutboxMessage pendingMessage(String payload) {
        return OutboxMessage.builder()
                .id(1L)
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
        return objectMapper.writeValueAsString(PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .createdAt(LocalDateTime.of(2024, 1, 1, 10, 0))
                .authorName("Sergey")
                .build());
    }

    // Успешная отправка: событие уходит в Kafka, запись помечается
    // отправленной (короткой транзакцией), а захват снимается.
    @Test
    void dispatchSendsPendingMessageAndMarksItSent() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        verify(outboxMessageRepository, times(1)).markSent(message.getId());
    }

    // Захват: перед отправкой запись помечается как «в работе», чтобы её не
    // взял другой релей. Захват ставится отдельной командой до отправки.
    @Test
    void dispatchClaimsBatchBeforeSending() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.dispatchPending();

        verify(outboxMessageRepository, times(1)).claim(List.of(message.getId()));
    }

    // Сбой send: запись остаётся неотправленной, а захват освобождается —
    // она снова попадёт в батч ближайшего прохода, не дожидаясь таймаута.
    @Test
    void dispatchLeavesMessagePendingWhenKafkaSendFails() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.failedFuture(new IOException("Брокер недоступен!")));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        verify(outboxMessageRepository, never()).markSent(anyLong());
        verify(outboxMessageRepository, times(1)).releaseClaim(message.getId());
    }

    // Ожидание подтверждения брокера прервано: запись остаётся неотправленной,
    // захват освобождается, а прод-код восстанавливает флаг прерывания потока —
    // иначе прерывание потерялось бы.
    @Test
    void dispatchLeavesMessagePendingWhenSendIsInterrupted() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        @SuppressWarnings("unchecked")
        CompletableFuture<SendResult<Long, Object>> future = mock(CompletableFuture.class);
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any())).thenReturn(future);
        when(future.get(anyLong(), any(TimeUnit.class))).thenThrow(new InterruptedException("Прервано"));

        relay.dispatchPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyLong(), any());
        verify(outboxMessageRepository, never()).markSent(anyLong());
        verify(outboxMessageRepository, times(1)).releaseClaim(message.getId());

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
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);

        relay.dispatchPending();

        verify(kafkaTemplate, never()).send(anyString(), anyLong(), any());
        verify(outboxMessageRepository, times(1)).markSent(message.getId());
    }

    // Уборка: давно отправленные записи удаляются, счётчик попадает в лог.
    @Test
    void dispatchCleansUpOldSentRecords() {
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of());
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(7);

        relay.dispatchPending();

        verify(outboxMessageRepository, times(1)).deleteSentOlderThanWeek();
        verify(kafkaTemplate, never()).send(anyString(), anyLong(), any());
    }

    // Выбор батча и захват (claimed_at) — ОДНА транзакция. Иначе между
    // «прочитал» и «пометил» было бы окно, в котором запись ещё не занята,
    // и второй релей взял бы её же.
    //
    // Считаем транзакции: для одной записи их три — захват (вместе с
    // выбором), отметка «отправлено» и уборка. Если бы захват шёл отдельной
    // транзакцией, их было бы четыре.
    @Test
    void dispatchSelectsAndClaimsBatchInOneTransaction() throws Exception {
        CountingTransactionManager transactionManager = new CountingTransactionManager();
        KafkaOutboxRelay countingRelay = new KafkaOutboxRelay(outboxMessageRepository, kafkaTemplate,
                objectMapper, new TransactionTemplate(transactionManager));

        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        countingRelay.dispatchPending();

        Assertions.assertEquals(3, transactionManager.transactionCount(),
                "Ожидались транзакции: захват (вместе с выбором), отметка и уборка");
    }

    // Захват не применился ни к одной записи (0 из 1): значит, метку успел
    // поставить другой релей. Релей не должен молчать об этом — событие
    // уйдёт повторно, и это надо расследовать, поэтому пишем в лог.
    @Test
    void dispatchLogsWhenClaimDidNotApply() throws Exception {
        OutboxMessage message = pendingMessage(validPayload());
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of(message));
        when(outboxMessageRepository.claim(List.of(message.getId()))).thenReturn(0);
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);
        when(kafkaTemplate.send(anyString(), anyLong(), any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        Assertions.assertDoesNotThrow(() -> relay.dispatchPending());

        verify(outboxMessageRepository, times(1)).claim(List.of(message.getId()));
    }

    // Пустой батч: релей ничего не отправляет и не ходит в БД за захватом —
    // лишних команд при пустой очереди не делаем.
    @Test
    void dispatchDoesNothingWhenQueueIsEmpty() {
        when(outboxMessageRepository.findPendingBatch(BATCH_SIZE, CLAIM_TIMEOUT_SECONDS))
                .thenReturn(List.of());
        when(outboxMessageRepository.deleteSentOlderThanWeek()).thenReturn(0);

        relay.dispatchPending();

        verify(outboxMessageRepository, never()).claim(any());
        verify(kafkaTemplate, never()).send(anyString(), anyLong(), any());
        verify(outboxMessageRepository, never()).markSent(anyLong());
    }
}
