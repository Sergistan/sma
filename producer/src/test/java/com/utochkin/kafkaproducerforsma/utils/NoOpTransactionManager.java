package com.utochkin.kafkaproducerforsma.utils;

import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * Менеджер транзакций-заглушка для юнит-тестов.
 * <p>
 * TransactionTemplate требует менеджера транзакций, но в юнит-тесте базы
 * нет: нужен лишь объект, который даёт TransactionTemplate выполнить
 * колбэк и не упасть. Этот менеджер ничего не коммитит и не откатывает —
 * настоящие транзакции проверяются интеграционными тестами на postgres.
 */
public class NoOpTransactionManager implements PlatformTransactionManager {

    // Аннотации @NonNull совпадают с контрактом Spring (его интерфейсы
    // объявлены в пакете с @NonNullApi): без них IDEA ругается, что
    // переопределение не подтверждает nullability оригинала.
    @Override
    @NonNull
    public TransactionStatus getTransaction(@Nullable TransactionDefinition definition) {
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
}
