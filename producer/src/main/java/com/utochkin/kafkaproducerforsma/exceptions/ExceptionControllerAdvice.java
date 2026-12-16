package com.utochkin.kafkaproducerforsma.exceptions;

import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.stream.Collectors;

/**
 * Центральный переводчик исключений в HTTP-ответы: каждому типу — свой статус
 * и тело ErrorResponse {"messageError": "..."}. Контроллеры при этом остаются
 * чистыми от try/catch.
 *
 * Базовый ResponseEntityExceptionHandler закрывает стандартные ошибки Spring
 * MVC (битый JSON, несовпадение типа path-переменной, неподдерживаемый метод
 * и т.п.) с их «родными» статусами — иначе общий обработчик ниже превратил бы
 * их всех в 500. Все ошибки, доехавшие сюда, логируются: 5xx — с полным
 * стектрейсом (HTTP-ответ клиенту его не несёт), 4xx — на уровне debug: это
 * вина клиента, а не сервера.
 */
@Slf4j
@RestControllerAdvice
public class ExceptionControllerAdvice extends ResponseEntityExceptionHandler {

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

    // Страховка для прочих некорректных значений аргументов (например, границы PageRequest).
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ExceptionHandler(IllegalArgumentException.class)
    public ErrorResponse handlerIllegalArgumentException(IllegalArgumentException e) {
        return new ErrorResponse(e.getMessage());
    }

    // Сбой объектного хранилища (RustFS/S3) — серверная проблема, не вина клиента.
    // Стектрейс первопричины остаётся в логах: HTTP-ответ его не несёт.
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    @ExceptionHandler(StorageException.class)
    public ErrorResponse handlerStorageException(StorageException storageException) {
        log.error("Сбой объектного хранилища", storageException);
        return new ErrorResponse(storageException.getMessage());
    }

    // Страховочная сетка для непредвиденных ошибок: клиенту — нейтральное
    // сообщение без деталей реализации, полный стектрейс — в лог.
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    @ExceptionHandler(Exception.class)
    public ErrorResponse handlerUnexpectedException(Exception e) {
        log.error("Непредвиденная ошибка при обработке запроса", e);
        return new ErrorResponse("Внутренняя ошибка сервера");
    }

    // Провал валидации @Valid у DTO из @RequestBody/@RequestPart:
    // сообщения полей склеиваются в одну читаемую строку.
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                   HttpHeaders headers, HttpStatusCode status,
                                                                   WebRequest request) {
        String message = ex.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        return super.handleExceptionInternal(ex, new ErrorResponse(message), headers, status, request);
    }

    // Нарушение ограничений на параметрах методов контроллера (например, границы page/size).
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
                                                                            HttpHeaders headers, HttpStatusCode status,
                                                                            WebRequest request) {
        return super.handleExceptionInternal(ex, new ErrorResponse(ex.getMessage()), headers, status, request);
    }

    // Единая воронка всех стандартных MVC-ошибок: пустое тело (часть обработчиков
    // базового класса не передаёт своё) заполняется ErrorResponse, серверные
    // статусы логируются с полным стектрейсом.
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                              HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("Ошибка Spring MVC ({}): {}", ex.getClass().getSimpleName(), ex.getMessage(), ex);
        }
        Object responseBody = body != null ? body : new ErrorResponse(ex.getMessage());
        return super.handleExceptionInternal(ex, responseBody, headers, statusCode, request);
    }
}
