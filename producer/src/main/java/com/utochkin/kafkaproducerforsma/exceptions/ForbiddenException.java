package com.utochkin.kafkaproducerforsma.exceptions;

/** Недостаточно прав (чужой ресурс или не-администратор); HTTP 403. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String msg) {
        super(msg);
    }
}
