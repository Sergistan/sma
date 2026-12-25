package com.utochkin.kafkaconsumerforsma.services.impl;

import com.utochkin.kafkaconsumerforsma.repositories.NotificationDeliveryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Уборка строк доставки: доставленные (SENT) записи старше недели
 * удаляются, иначе таблица растёт бесконечно.
 * <p>
 * Недоставленные (PENDING) строки не трогаются: это очередь повторной
 * доставки, и удалять её нельзя — письмо потерялось бы навсегда.
 */
@Component
@Slf4j
public class NotificationDeliveryCleanup {

    private final NotificationDeliveryRepository deliveryRepository;
    private final TransactionTemplate transactionTemplate;
    private final int retentionDays;

    // Конструктор получает репозиторий, шаблон транзакции и срок хранения
    // доставок из конфигурации: уборка обязана идти в своей транзакции.
    public NotificationDeliveryCleanup(NotificationDeliveryRepository deliveryRepository,
                                       TransactionTemplate transactionTemplate,
                                       @Value("${sma.notification.retention-days:7}") int retentionDays) {
        this.deliveryRepository = deliveryRepository;
        this.transactionTemplate = transactionTemplate;
        this.retentionDays = retentionDays;
    }

    // Раз в сутки: удаляем доставленные строки старше срока хранения.
    @Scheduled(cron = "${sma.notification.cleanup-cron:0 0 13 * * *}")
    public void removeOldSentDeliveries() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        // Метод execute возвращает Integer (в общем случае — nullable), а колбэк
        // отдаёт int: null здесь невозможен, но чтобы распаковка не была
        // «неявным предположением», проверяем явно через requireNonNull.
        int removed = Objects.requireNonNull(
                transactionTemplate.execute(status -> deliveryRepository.deleteSentOlderThan(cutoff)),
                "Транзакция уборки строк доставки вернула null");
        if (removed > 0) {
            log.info("Очистка строк доставки: удалено {} доставленных записей старше {} дней",
                    removed, retentionDays);
        }
    }
}
