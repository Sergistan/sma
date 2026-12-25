package com.utochkin.kafkaconsumerforsma.services;

import com.utochkin.kafkaconsumerforsma.repositories.NotificationDeliveryRepository;
import com.utochkin.kafkaconsumerforsma.services.impl.NotificationDeliveryCleanup;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Уборка строк доставки: доставленные (SENT) записи старше срока
 * хранения удаляются, недоставленные (PENDING) — нет.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationDeliveryCleanupTest {

    // Срок хранения строк доставки в днях: столько дней живут отправленные письма.
    private static final int RETENTION_DAYS = 7;

    @Mock
    private NotificationDeliveryRepository deliveryRepository;
    @Mock
    private PlatformTransactionManager transactionManager;

    // Хелпер собирает уборщика со сроком хранения 7 дней: транзакция
    // «стартует», callback выполняется, коммит — no-op, поэтому БД не нужна.
    private NotificationDeliveryCleanup cleanup() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        return new NotificationDeliveryCleanup(deliveryRepository,
                new TransactionTemplate(transactionManager), RETENTION_DAYS);
    }

    // Отсечка = «сейчас минус срок хранения»: ровно эта дата уходит в
    // запрос удаления.
    @Test
    void removeOldSentDeliveriesCutsByRetentionDays() {
        when(deliveryRepository.deleteSentOlderThan(any(LocalDateTime.class))).thenReturn(3);

        cleanup().removeOldSentDeliveries();

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(deliveryRepository).deleteSentOlderThan(cutoff.capture());
        LocalDateTime expected = LocalDateTime.now().minusDays(7);
        Assertions.assertTrue(Math.abs(Duration.between(expected, cutoff.getValue()).toSeconds()) < 60,
                "Отсечка должна быть «сейчас минус 7 дней»: " + cutoff.getValue());
    }

    // Ничего не удалено — удаление отработало вхолостую, ошибок нет.
    @Test
    void removeOldSentDeliveriesDoesNothingWhenThereIsNothingToRemove() {
        when(deliveryRepository.deleteSentOlderThan(any(LocalDateTime.class))).thenReturn(0);

        Assertions.assertDoesNotThrow(() -> cleanup().removeOldSentDeliveries());
    }
}
