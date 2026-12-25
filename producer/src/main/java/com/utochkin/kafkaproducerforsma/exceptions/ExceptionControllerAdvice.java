package com.utochkin.kafkaproducerforsma.exceptions;

import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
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
 * <p>
 * Базовый ResponseEntityExceptionHandler закрывает стандартные ошибки Spring
 * MVC (битый JSON, несовпадение типа path-переменной, неподдерживаемый метод
 * и т.п.) с их «родными» статусами — иначе общий обработчик ниже превратил бы
 * их всех в 500. Все ошибки, доехавшие сюда, логируются: 5xx — с полным
 * стектрейсом (HTTP-ответ клиенту его не несёт), 4xx — на уровне debug: это
 * вина клиента, а не сервера.
 * <p>
 * Ошибки безопасности переводятся явно: AccessDeniedException -> 403,
 * AuthenticationCredentialsNotFoundException -> 401. Иначе они попали бы в
 * «сетку» для непредвиденных ошибок, и клиент получил бы 500 вместо
 * правильного кода.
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

    // Отказ Spring Security (AccessDeniedException): это 403, а не 500.
    // Без отдельного обработчика сообщение попало бы в «сетку» для
    // непредвиденных ошибок, и клиент получал бы 500 вместо 403.
    // Обработчик нужен на будущее: сейчас все админ-эндпоинты закрыты ещё и
    // правилом URL, поэтому до @PreAuthorize дело не доходит.
    @ResponseStatus(HttpStatus.FORBIDDEN)
    @ExceptionHandler(AccessDeniedException.class)
    public ErrorResponse handlerAccessDeniedException(AccessDeniedException accessDeniedException) {
        log.debug("Доступ запрещён: {}", accessDeniedException.getMessage());
        return new ErrorResponse("Ошибка: доступ запрещён!");
    }

    // Запрос без аутентификации (токена нет или он недействителен) — 401.
    // Такой запрос обычно отсекается цепочкой безопасности раньше, но если
    // пользователя нет в контексте (SecurityUtils), ошибка должна остаться
    // «нет токена», а не превратиться в 500.
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    @ExceptionHandler(AuthenticationCredentialsNotFoundException.class)
    public ErrorResponse handlerAuthenticationCredentialsNotFound(AuthenticationCredentialsNotFoundException e) {
        log.debug("Аутентификация не найдена: {}", e.getMessage());
        return new ErrorResponse("Требуется аутентификация.");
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
    // @NonNull/@Nullable повторяют контракт ResponseEntityExceptionHandler
    // (его методы объявлены в пакете с @NonNullApi): без них IDEA ругается,
    // что переопределение не подтверждает nullability оригинала. Тело
    // ответа (body) в оригинале @Nullable — поэтому здесь оно тоже
    // @Nullable, иначе проверка body != null стала бы «всегда истинной».
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex,
                                                                   @NonNull HttpHeaders headers,
                                                                   @NonNull HttpStatusCode status,
                                                                   @NonNull WebRequest request) {
        String message = ex.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        return super.handleExceptionInternal(ex, new ErrorResponse(message), headers, status, request);
    }

    // Нарушение ограничений на параметрах методов контроллера (например, границы page/size).
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(@NonNull HandlerMethodValidationException ex,
                                                                            @NonNull HttpHeaders headers,
                                                                            @NonNull HttpStatusCode status,
                                                                            @NonNull WebRequest request) {
        return super.handleExceptionInternal(ex, new ErrorResponse(ex.getMessage()), headers, status, request);
    }

    // Единая воронка всех стандартных MVC-ошибок: пустое тело (часть обработчиков
    // базового класса не передаёт своё) заполняется ErrorResponse, серверные
    // статусы логируются с полным стектрейсом.
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(@NonNull Exception ex, @Nullable Object body,
                                                              @NonNull HttpHeaders headers,
                                                              @NonNull HttpStatusCode statusCode,
                                                              @NonNull WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("Ошибка Spring MVC ({}): {}", ex.getClass().getSimpleName(), ex.getMessage(), ex);
        }
        Object responseBody = body != null ? body : new ErrorResponse(ex.getMessage());
        return super.handleExceptionInternal(ex, responseBody, headers, statusCode, request);
    }
}
