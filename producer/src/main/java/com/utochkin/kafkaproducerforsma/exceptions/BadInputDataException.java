package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Некорректные входные данные: нарушение валидации, дубликаты, запрещённые
 * действия. Маппится в HTTP 400: ошибка на стороне клиента, повтор того же
 * запроса без изменений ничего не исправит.
 */
public class BadInputDataException extends RuntimeException{
    // Текст ошибки готовит вызывающий код: клиенту нужен конкретный ответ,
    // а не общая формулировка про «некорректные данные».
    public BadInputDataException(String msg) {
        super(msg);
    }
}
