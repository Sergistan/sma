package com.utochkin.kafkaproducerforsma.utils;

import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Менеджер транзакций-заглушка, который СЧИТАЕТ транзакции.
 * <p>
 * Нужен, чтобы проверить инвариант релея outbox: выбор батча и установка
 * метки claimed_at должны идти в ОДНОЙ транзакции. Если бы они шли
 * раздельно, между «прочитал» и «пометил» было бы окно, в котором запись
 * ещё не занята, и второй релей взял бы её же.
 * <p>
 * Сама транзакция здесь фиктивная: коммитить и откатывать нечего, нужен
 * лишь счётчик began() — по нему видно, сколько транзакций открыл код.
 */
public class CountingTransactionManager implements PlatformTransactionManager {

    // Сколько раз открывали транзакцию.
    private final AtomicInteger transactions = new AtomicInteger();

    // Аннотации @NonNull совпадают с контрактом Spring (его интерфейсы
    // объявлены в пакете с @NonNullApi): без них IDEA ругается, что
    // переопределение не подтверждает nullability оригинала.
    @Override
    @NonNull
    public TransactionStatus getTransaction(@Nullable TransactionDefinition definition) {
        transactions.incrementAndGet();
        return new SimpleTransactionStatus();
    }

    @Override
    public void commit(@Nullable TransactionStatus status) {
        // Транзакции нет: коммитить нечего.
    }

    @Override
    public void rollback(@Nullable TransactionStatus status) {
        // Транзакции нет: откатывать нечего.
    }

    // Сколько транзакций открыл код под счётчиком.
    public int transactionCount() {
        return transactions.get();
    }
}
