package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Сбой объектного хранилища (RustFS/S3): сеть, авторизация, бакет, загрузка
 * или удаление объекта. Это серверная проблема — HTTP 500, а не 400:
 * клиент своим запросом её не исправит.
 */
public class StorageException extends RuntimeException {

    // Причина сохраняется вместе с сообщением: без неё в логах нет стектрейса,
    // и сбой хранилища невозможно расследовать.
    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
