package com.utochkin.kafkaconsumerforsma.exceptions;

/**
 * Ошибка доставки уведомлений: часть писем не удалось отправить.
 * <p>
 * Исключение уходит наружу из сервиса рассылки, чтобы Kafka повторила
 * событие: недоставленные адресаты остаются в очереди (строки PENDING) и
 * будут отправлены повторно, а уже доставленные (SENT) повторно не
 * отправляются.
 */
public class NotificationDeliveryException extends RuntimeException {

    // Конструктор с текстом причины: в сообщение попадает число недоставленных
    // адресатов и идентификатор события, по которому их можно найти.
    public NotificationDeliveryException(String message) {
        super(message);
    }
}
