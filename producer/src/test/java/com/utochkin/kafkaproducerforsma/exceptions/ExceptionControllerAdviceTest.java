package com.utochkin.kafkaproducerforsma.exceptions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import jakarta.validation.Valid;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Objects;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Юнит-тесты переводчика исключений: заглушка-контроллер бросает исключения,
 * standalone MockMvc прогоняет их через advice. Проверяются статус и тело
 * ErrorResponse для 413 (лимит файла), 500 (сбой хранилища и непредвиденные
 * ошибки — без утечки деталей), 404 (нет ресурса, нет чата, нет сообщения),
 * 400 (некорректный аргумент) и провала @Valid у тела.
 * Отдельно проверяется, что 5xx попадают в лог со стектрейсом: в ответе
 * клиенту деталей нет, но в логах ошибка нужна.
 * Часть веток handleExceptionInternal (логирование 5xx и собственное тело
 * ответа) снаружи не воспроизводится — их проверяют прямые вызовы advice.
 */
class ExceptionControllerAdviceTest {

    private MockMvc mvc;

    // Сам advice: нужен для прямых вызовов handleExceptionInternal — часть
    // веток (5xx, собственное тело ответа) недостижима снаружи, через HTTP.
    private ExceptionControllerAdvice advice;

    // Сборщик записей лога advice: позволяет проверить, что 5xx не «теряются».
    private ListAppender<ILoggingEvent> logAppender;
    private Logger adviceLogger;

    // Заглушка вместо боевого контроллера: каждый эндпоинт бросает свой тип
    // исключения, чтобы advice отработал штатный сценарий обработки ошибки.
    @RestController
    static class ThrowingController {

        // Ответ эндпоинта с валидным телом: тело не важно (проверяется
        // код 400 и перечисление полей), но оно должно быть.
        private static final String VALIDATION_OK = "ok";

        // Сбой хранилища: StorageException с причиной внутри — проверяется
        // маппинг в 500 и отсутствие причины в теле ответа.
        @GetMapping("/throw-storage")
        public String throwStorage() {
            throw new StorageException("Не удалось загрузить картинку в хранилище",
                    new IOException("Соединение сброшено"));
        }

        // Некорректные входные данные: BadInputDataException превращается в 400.
        @GetMapping("/throw-bad-input")
        public String throwBadInput() {
            throw new BadInputDataException("Некорректный файл картинки");
        }

        // Отказ в доступе: ForbiddenException превращается в 403.
        @GetMapping("/throw-forbidden")
        public String throwForbidden() {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        // Превышение multipart-лимита: MaxUploadSizeExceededException
        // превращается в 413.
        @GetMapping("/throw-upload-size")
        public String throwUploadSize() {
            throw new MaxUploadSizeExceededException(10_000_000);
        }

        // Непредвиденная ошибка: обычное исключение превращается в 500
        // с нейтральным сообщением.
        @GetMapping("/throw-unexpected")
        public String throwUnexpected() {
            throw new IllegalStateException("Внутренние детали реализации");
        }

        // Отсутствующий статический ресурс: NoResourceFoundException
        // сохраняет свой статус 404.
        @GetMapping("/throw-no-resource")
        public String throwNoResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "missing");
        }

        // Отсутствие чата: ChatNotFoundException сохраняет свой статус 404.
        @GetMapping("/throw-chat-not-found")
        public String throwChatNotFound() {
            throw new ChatNotFoundException();
        }

        // Отсутствие сообщения: MessageNotFoundException сохраняет свой статус 404.
        @GetMapping("/throw-message-not-found")
        public String throwMessageNotFound() {
            throw new MessageNotFoundException();
        }

        // Некорректное значение аргумента: IllegalArgumentException
        // превращается в 400.
        @GetMapping("/throw-illegal-argument")
        public String throwIllegalArgument() {
            throw new IllegalArgumentException("Некорректное значение параметра");
        }

        // Отказ Spring Security (AccessDeniedException): это 403, а не 500.
        // Без отдельного обработчика сообщение попало бы в «сетку» для
        // непредвиденных ошибок, и клиент получил бы 500 вместо 403.
        @GetMapping("/throw-access-denied")
        public String throwAccessDenied() {
            throw new AccessDeniedException("Доступ к ресурсу запрещён");
        }

        // Запрос без аутентификации: AuthenticationCredentialsNotFoundException
        // переводится в 401 (а не 500).
        @GetMapping("/throw-no-credentials")
        public String throwNoCredentials() {
            throw new AuthenticationCredentialsNotFoundException("В контексте безопасности нет пользователя");
        }

        // Эндпоинт с @Valid-телом: пустые поля LoginRequest должны дать 400
        // с сообщениями по каждому полю.
        @PostMapping("/throw-validation")
        public String throwValidation(@Valid @RequestBody LoginRequest request) {
            return VALIDATION_OK;
        }
    }

    // Подготовка окружения перед каждым тестом: собирается MockMvc с advice
    // и включается сборщик записей лога для проверки серверных ошибок.
    @BeforeEach
    void setUp() {
        advice = new ExceptionControllerAdvice();
        mvc = MockMvcBuilders
                .standaloneSetup(new ThrowingController())
                .setControllerAdvice(advice)
                .build();

        logAppender = new ListAppender<>();
        logAppender.start();
        adviceLogger = (Logger) LoggerFactory.getLogger(ExceptionControllerAdvice.class);
        adviceLogger.addAppender(logAppender);
    }

    // Очистка после каждого теста: сборщик лога отсоединяется и останавливается,
    // чтобы записи одного теста не попали в проверки другого.
    @AfterEach
    void tearDown() {
        adviceLogger.detachAppender(logAppender);
        logAppender.stop();
    }

    // Некорректные входные данные дают 400 с текстом ошибки в messageError:
    // клиент должен видеть причину отказа, а не пустой ответ.
    @Test
    void badInputDataResponds400() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-bad-input"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Некорректный файл картинки"));
    }

    // Отказ в доступе даёт 403, а не 400: так клиент отличает «нет прав»
    // от «плохие данные» и не повторяет запрос без изменения.
    @Test
    void forbiddenResponds403() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Превышение multipart-лимита даёт 413. Тело заполняется advice'ом,
    // потому что базовый ResponseEntityExceptionHandler статус отдаёт, а тело — нет.
    @Test
    void uploadSizeExceededResponds413() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-upload-size"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Maximum upload size of 10000000 bytes exceeded"));
    }

    // Сбой хранилища даёт 500 с понятным сообщением, а полный стектрейс
    // остаётся в логах (log.error в хендлере): причина (connection reset)
    // клиенту не раскрывается.
    @Test
    void storageExceptionResponds500() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-storage"))
                .andExpect(status().isInternalServerError())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Не удалось загрузить картинку в хранилище"))
                .andExpect(content().string(not(containsString("Соединение сброшено"))));

        assertLoggedWithStackTrace("Сбой объектного хранилища");
    }

    // Непредвиденная ошибка даёт 500 с нейтральным сообщением без деталей:
    // детали реализации клиенту не раскрываются, но попадают в лог.
    @Test
    void unexpectedExceptionResponds500WithNeutralMessage() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Внутренняя ошибка сервера"))
                .andExpect(content().string(not(containsString("внутренние детали реализации"))));

        assertLoggedWithStackTrace("Непредвиденная ошибка при обработке запроса");
    }

    // Стандартная MVC-ошибка «ресурс не найден» сохраняет свой статус 404,
    // а не превращается в 500 общим обработчиком.
    @Test
    void noResourceFoundResponds404() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-no-resource"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("No static resource missing."));
    }

    // Провал @Valid у тела запроса даёт 400, а сообщения полей склеиваются
    // через "; ". Проверяем состав (упомянуты оба поля, склейка ровно из двух
    // сообщений), а не точную формулировку и не порядок полей.
    @Test
    void methodArgumentNotValidResponds400() throws Exception {
        mvc.perform(MockMvcRequestBuilders
                        .post("/throw-validation")
                        .contentType("application/json")
                        .content("{\"name\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError", allOf(
                        containsString("Имя"),
                        containsString("Пароль"),
                        matchesPattern("^[^;]+; [^;]+$"))));
    }

    // Отсутствие чата даёт 404 с собственным текстом обработчика, а не
    // общим сообщением об ошибке.
    @Test
    void chatNotFoundResponds404() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-chat-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: чат не найден!"));
    }

    // Отсутствие сообщения даёт 404 с собственным текстом обработчика, а не
    // общим сообщением об ошибке.
    @Test
    void messageNotFoundResponds404() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-message-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: сообщение не найдено!"));
    }

    // Отказ Spring Security даёт 403, а не 500: «нет прав» — это ответ
    // клиенту, а не внутренняя ошибка сервера.
    @Test
    void accessDeniedResponds403() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // Запрос без аутентификации даёт 401, а не 500: клиент должен знать,
    // что надо повторить вход, а не ловить «внутреннюю ошибку».
    @Test
    void authenticationCredentialsNotFoundResponds401() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-no-credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Требуется аутентификация."));
    }

    // Некорректное значение аргумента даёт 400 — страховка на границы
    // PageRequest и прочие «некорректные значения».
    @Test
    void illegalArgumentResponds400() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-illegal-argument"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Некорректное значение параметра"));
    }

    // Серверная ошибка логируется со стектрейсом, а тело ответа — ErrorResponse
    // с сообщением исключения (свой body обработчик не передал, значит advice
    // подставляет его сам).
    @Test
    void handleExceptionInternalLogsServerErrorAndBuildsErrorResponse() {
        Exception cause = new IllegalStateException("Внутренний сбой");

        ResponseEntity<Object> response = Objects.requireNonNull(
                advice.handleExceptionInternal(cause, null, new HttpHeaders(),
                        HttpStatus.INTERNAL_SERVER_ERROR, webRequest()),
                "Ответ не может быть null");

        // getStatusCode() помечен в Spring как @Nullable (у ResponseEntity
        // статус может быть не выставлен), поэтому сначала проверяем, что
        // статус есть, и только потом сравниваем.
        HttpStatusCode statusCode = response.getStatusCode();
        Assertions.assertNotNull(statusCode, "Ответ должен содержать статус");
        Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, statusCode);
        Assertions.assertInstanceOf(ErrorResponse.class, response.getBody());
        Assertions.assertEquals("Внутренний сбой", ((ErrorResponse) response.getBody()).getMessageError());

        // Ветка 5xx обязана оставить след в логах: клиенту детали не
        // отдаются, поэтому лог — единственное место, где ошибка видна.
        assertLoggedWithStackTrace("Ошибка Spring MVC (IllegalStateException): Внутренний сбой");
    }

    // Тело, которое передал обработчик (body != null), advice не заменяет:
    // в ответе остаётся ровно то тело, которое подготовил обработчик.
    @Test
    void handleExceptionInternalKeepsProvidedBody() {
        ErrorResponse body = new ErrorResponse("готовое тело ошибки");

        ResponseEntity<Object> response = Objects.requireNonNull(
                advice.handleExceptionInternal(new IllegalStateException("Внутренний сбой"),
                        body, new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest()),
                "Ответ не может быть null");

        HttpStatusCode statusCode = response.getStatusCode();
        Assertions.assertNotNull(statusCode, "Ответ должен содержать статус");
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, statusCode);
        Assertions.assertSame(body, response.getBody());
    }

    // Запрос-заглушка для прямых вызовов advice: от WebRequest здесь ничего
    // не зависит, но базовый класс ожидает непустой объект.
    private WebRequest webRequest() {
        return new ServletWebRequest(new MockHttpServletRequest());
    }

    // Серверная ошибка обязана попасть в лог со стектрейсом: клиенту детали
    // не отдаются, поэтому лог — единственное место, где ошибка видна.
    private void assertLoggedWithStackTrace(String expectedMessage) {
        List<ILoggingEvent> errors = logAppender.list.stream()
                .filter(event -> event.getLevel() == Level.ERROR)
                .toList();

        Assertions.assertFalse(errors.isEmpty(), "Ожидалась запись уровня ERROR в лог advice");
        ILoggingEvent event = errors.get(errors.size() - 1);
        Assertions.assertEquals(expectedMessage, event.getFormattedMessage());
        Assertions.assertNotNull(event.getThrowableProxy(), "В лог должен уйти стектрейс исключения");
        Assertions.assertTrue(event.getThrowableProxy().getStackTraceElementProxyArray().length > 0,
                "В лог должен уйти стектрейс, а не только сообщение");
    }
}
