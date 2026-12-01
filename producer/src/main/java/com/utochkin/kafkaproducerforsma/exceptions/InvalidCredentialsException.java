package com.utochkin.kafkaproducerforsma.exceptions;

public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("Incorrect username and/or password");
    }
}
