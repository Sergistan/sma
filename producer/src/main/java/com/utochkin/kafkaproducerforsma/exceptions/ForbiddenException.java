package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Недостаточно прав: чужой ресурс или не-администратор. Маппится в HTTP 403:
 * запрос понятен и корректен, но выполнять его текущему пользователю нельзя.
 */
public class ForbiddenException extends RuntimeException {

    // Текст ошибки передаёт вызывающий код: он объясняет, почему доступ закрыт,
    // иначе клиент не отличит «чужой ресурс» от «нет прав на роль».
    public ForbiddenException(String msg) {
        super(msg);
    }
}
