package com.utochkin.kafkaproducerforsma.exceptions.controllerAdvice;

import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.exceptions.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Центральный переводчик исключений в HTTP-ответы: каждому типу — свой статус
 * и тело ErrorResponse {"messageError": "..."}. Контроллеры при этом остаются
 * чистыми от try/catch.
 */
@RestControllerAdvice
public class ExceptionControllerAdvice {

    // Недостаточно прав (чужой ресурс или не-администратор).
    @ResponseStatus(HttpStatus.FORBIDDEN)
    @ExceptionHandler(ForbiddenException.class)
    public ErrorResponse handlerForbiddenException(ForbiddenException forbiddenException) {
        return new ErrorResponse(forbiddenException.getMessage());
    }

    // Неверное имя или пароль при логине.
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ExceptionHandler(InvalidCredentialsException.class)
    public ErrorResponse handlerInvalidCredentialsException(InvalidCredentialsException invalidCredentialsException) {
        return new ErrorResponse(invalidCredentialsException.getMessage());
    }

    // Пользователь не найден.
    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ExceptionHandler(UserNotFoundException.class)
    public ErrorResponse handlerUserNotFoundException(UserNotFoundException userNotFoundException) {
        return new ErrorResponse(userNotFoundException.getMessage());
    }

    // Пост не найден.
    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ExceptionHandler(PostNotFoundException.class)
    public ErrorResponse handlerPostNotFoundException(PostNotFoundException postNotFoundException) {
        return new ErrorResponse(postNotFoundException.getMessage());
    }

    // Чат не найден.
    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ExceptionHandler(ChatNotFoundException.class)
    public ErrorResponse handlerChatNotFoundException(ChatNotFoundException chatNotFoundException) {
        return new ErrorResponse(chatNotFoundException.getMessage());
    }

    // Сообщение чата не найдено.
    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ExceptionHandler(MessageNotFoundException.class)
    public ErrorResponse handlerMessageNotFoundException(MessageNotFoundException messageNotFoundException) {
        return new ErrorResponse(messageNotFoundException.getMessage());
    }

    // Некорректные входные данные (валидация, дубли, нарушения правил).
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ExceptionHandler(BadInputDataException.class)
    public ErrorResponse handlerBadInputDataException(BadInputDataException badInputDataException) {
        return new ErrorResponse(badInputDataException.getMessage());
    }

    // Файл картинки больше лимита multipart-загрузки.
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ErrorResponse handlerMaxUploadSizeExceededException(MaxUploadSizeExceededException maxUploadSizeExceededException) {
        return new ErrorResponse(maxUploadSizeExceededException.getMessage());
    }

}
