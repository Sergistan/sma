package com.utochkin.kafkaproducerforsma.exceptions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Юнит-тесты переводчика исключений: dummy-контроллер бросает исключения,
 * standalone MockMvc прогоняет их через advice. Проверяются статус и тело
 * ErrorResponse для 413 (лимит файла), 500 (сбой хранилища и непредвиденные
 * ошибки — без утечки деталей), 404 (нет ресурса) и провала @Valid у тела.
 * Отдельно проверяется, что 5xx попадают в лог со стектрейсом: в ответе
 * клиенту деталей нет, но в логах ошибка нужна.
 */
class ExceptionControllerAdviceTest {

    private MockMvc mvc;

    // Сборщик записей лога advice: позволяет проверить, что 5xx не «теряются».
    private ListAppender<ILoggingEvent> logAppender;
    private Logger adviceLogger;

    @RestController
    static class ThrowingController {

        @GetMapping("/throw-storage")
        public String throwStorage() {
            throw new StorageException("Не удалось загрузить картинку в хранилище",
                    new java.io.IOException("connection reset"));
        }

        @GetMapping("/throw-bad-input")
        public String throwBadInput() {
            throw new BadInputDataException("Некорректный файл картинки");
        }

        @GetMapping("/throw-forbidden")
        public String throwForbidden() {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        @GetMapping("/throw-upload-size")
        public String throwUploadSize() {
            throw new MaxUploadSizeExceededException(10_000_000);
        }

        @GetMapping("/throw-unexpected")
        public String throwUnexpected() {
            throw new IllegalStateException("внутренние детали реализации");
        }

        @GetMapping("/throw-no-resource")
        public String throwNoResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "missing");
        }

        @PostMapping("/throw-validation")
        public String throwValidation(@jakarta.validation.Valid @RequestBody LoginRequest request) {
            return "ok";
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders
                .standaloneSetup(new ThrowingController())
                .setControllerAdvice(new ExceptionControllerAdvice())
                .build();

        logAppender = new ListAppender<>();
        logAppender.start();
        adviceLogger = (Logger) LoggerFactory.getLogger(ExceptionControllerAdvice.class);
        adviceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        adviceLogger.detachAppender(logAppender);
        logAppender.stop();
    }

    // 400: некорректные входные данные.
    @Test
    void badInputDataResponds400() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-bad-input"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Некорректный файл картинки"));
    }

    // 403: отказ в доступе.
    @Test
    void forbiddenResponds403() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: доступ запрещён!"));
    }

    // 413: файл картинки больше multipart-лимита. Тело заполняется advice'ом,
    // потому что базовый ResponseEntityExceptionHandler статус отдаёт, а тело — нет.
    @Test
    void uploadSizeExceededResponds413() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-upload-size"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Maximum upload size of 10000000 bytes exceeded"));
    }

    // 500: сбой хранилища — клиенту понятное сообщение, полный стектрейс
    // остаётся в логах (log.error в хендлере). Причина (connection reset)
    // клиенту не раскрывается.
    @Test
    void storageExceptionResponds500() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-storage"))
                .andExpect(status().isInternalServerError())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Не удалось загрузить картинку в хранилище"))
                .andExpect(content().string(not(containsString("connection reset"))));

        assertLoggedWithStackTrace("Сбой объектного хранилища");
    }

    // 500: непредвиденная ошибка — нейтральное сообщение без деталей.
    @Test
    void unexpectedExceptionResponds500WithNeutralMessage() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Внутренняя ошибка сервера"))
                .andExpect(content().string(not(containsString("внутренние детали реализации"))));

        assertLoggedWithStackTrace("Непредвиденная ошибка при обработке запроса");
    }

    // 404: стандартная MVC-ошибка «ресурс не найден» сохраняет свой статус,
    // а не превращается в 500 общим обработчиком.
    @Test
    void noResourceFoundResponds404() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/throw-no-resource"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("No static resource missing."));
    }

    // 400: провал @Valid у тела запроса — сообщения полей склеиваются
    // через "; ". Проверяем состав (упомянуты оба поля, склейка ровно из двух
    // сообщений), а не точную формулировку и не порядок полей: и то и другое
    // задаётся DTO, а не advice'ом, и может меняться независимо.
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
