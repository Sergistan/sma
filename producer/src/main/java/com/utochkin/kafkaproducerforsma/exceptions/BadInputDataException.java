package com.utochkin.kafkaproducerforsma.exceptions;

/** Некорректные входные данные (валидация, дубли, нарушения правил); HTTP 400. */
public class BadInputDataException extends RuntimeException{
    public BadInputDataException(String msg) {
        super(msg);
    }
}
