package com.utochkin.kafkaproducerforsma.dto;

import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

/**
 * Проверка ограничений валидации request-DTO напрямую через Hibernate Validator.
 * <p>
 * Через HTTP эти ограничения почти не срабатывают: контроллеры принимают
 * DTO с @Valid, а большинство тестов контроллеров шлют заведомо корректные
 * данные. Поэтому каждое ограничение ({@code @NotNull}, {@code @Positive},
 * {@code @NotBlank}, {@code @Size}, {@code @Email}) проверяется здесь — на
 * самом DTO, без Spring-контекста.
 * <p>
 * Проверяются конкретные поля и конкретные тексты сообщений: сообщения
 * показываются клиенту в теле 400-го ответа, поэтому их текст тоже часть
 * контракта.
 */
class RequestDtoValidationTest {

    // Общее состояние класса: фабрика и валидатор нужны всем проверкам DTO.
    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    // Валидатор создаётся один раз на весь класс: он тяжёлый, а все проверки
    // ниже используют один и тот же экземпляр.
    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    // Фабрика валидатора закрывается после всех проверок: освобождаем ресурсы,
    // которые она держит.
    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    // Корректные id участников чата — нарушений нет: валидатор не должен
    // ругаться на валидные данные.
    @Test
    void createChatRequestAcceptsPositiveUserIds() {
        Set<ConstraintViolation<Object>> violations = violations(
                CreateChatRequest.builder().firstUserId(1L).secondUserId(2L).build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустое значение (null) в id участника: срабатывает @NotNull, чтобы чат
    // нельзя было создать без участников.
    @Test
    void createChatRequestRejectsNullUserIds() {
        Set<ConstraintViolation<Object>> violations = violations(
                CreateChatRequest.builder().firstUserId(null).secondUserId(null).build());

        assertViolation(violations, "firstUserId", "FirstUserId не должен быть null.");
        assertViolation(violations, "secondUserId", "SecondUserId не должен быть null.");
    }

    // Ноль и отрицательное число — не положительные id: срабатывает @Positive,
    // потому что id участника в базе положителен по определению.
    @Test
    void createChatRequestRejectsNonPositiveUserIds() {
        Set<ConstraintViolation<Object>> violations = violations(
                CreateChatRequest.builder().firstUserId(0L).secondUserId(-1L).build());

        assertViolation(violations, "firstUserId", "FirstUserId должен быть положительным числом.");
        assertViolation(violations, "secondUserId", "SecondUserId должен быть положительным числом.");
    }

    // Корректный messageId — нарушений нет: валидатор не должен ругаться
    // на валидные данные.
    @Test
    void deleteMessageRequestAcceptsPositiveMessageId() {
        Set<ConstraintViolation<Object>> violations = violations(
                DeleteMessageRequest.builder().messageId(1L).build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустое значение (null) в messageId: срабатывает @NotNull, чтобы удаление
    // нельзя было запустить без указания сообщения.
    @Test
    void deleteMessageRequestRejectsNullMessageId() {
        Set<ConstraintViolation<Object>> violations = violations(
                DeleteMessageRequest.builder().messageId(null).build());

        assertViolation(violations, "messageId", "Id сообщения не должен быть null.");
    }

    // Нулевой messageId — не положительное число: срабатывает @Positive.
    @Test
    void deleteMessageRequestRejectsNonPositiveMessageId() {
        Set<ConstraintViolation<Object>> violations = violations(
                DeleteMessageRequest.builder().messageId(0L).build());

        assertViolation(violations, "messageId", "Id сообщения должен быть положительным числом.");
    }

    // Корректные имя и пароль — нарушений нет: валидатор не должен ругаться
    // на валидные данные.
    @Test
    void loginRequestAcceptsValidCredentials() {
        Set<ConstraintViolation<Object>> violations = violations(
                LoginRequest.builder().name("Sergey").password("111").build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустое значение (null) в строковом поле: @NotBlank считает null пустым,
    // а @Size на null не срабатывает (null — «нет значения», длины у него нет).
    @Test
    void loginRequestRejectsNullCredentials() {
        Set<ConstraintViolation<Object>> violations = violations(
                LoginRequest.builder().name(null).password(null).build());

        assertViolation(violations, "name", "Имя не должно быть пустым.");
        assertViolation(violations, "password", "Пароль не должен быть пустым.");
    }

    // Пустая строка и строка из одних пробелов — для @NotBlank это одно и то же.
    @Test
    void loginRequestRejectsBlankCredentials() {
        Set<ConstraintViolation<Object>> violations = violations(
                LoginRequest.builder().name("   ").password("").build());

        assertViolation(violations, "name", "Имя не должно быть пустым.");
        assertViolation(violations, "password", "Пароль не должен быть пустым.");
    }

    // Строка в 256 символов — длиннее лимита varchar(255) в БД: срабатывает
    // @Size, чтобы запрос не падал на уровне базы данных.
    @Test
    void loginRequestRejectsTooLongCredentials() {
        Set<ConstraintViolation<Object>> violations = violations(
                LoginRequest.builder().name(longText()).password(longText()).build());

        assertViolation(violations, "name", "Длина имени не должна превышать 255 символов.");
        assertViolation(violations, "password", "Длина пароля не должна превышать 255 символов.");
    }

    // Корректные описание и текст поста — нарушений нет: валидатор не должен
    // ругаться на валидные данные.
    @Test
    void postRequestAcceptsValidDescriptionAndMessage() {
        Set<ConstraintViolation<Object>> violations = violations(
                PostRequest.builder().description("Описание").message("Сообщение").build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустые описание и текст поста — для @NotBlank это одно и то же:
    // публикация без содержимого не должна проходить валидацию.
    @Test
    void postRequestRejectsBlankDescriptionAndMessage() {
        Set<ConstraintViolation<Object>> violations = violations(
                PostRequest.builder().description(" ").message("").build());

        assertViolation(violations, "description", "Описание не должно быть пустым.");
        assertViolation(violations, "message", "Сообщение не должно быть пустым.");
    }

    // Слишком длинные описание и текст поста — срабатывает @Size: иначе запись
    // не поместится в колонки varchar(255) базы данных.
    @Test
    void postRequestRejectsTooLongDescriptionAndMessage() {
        Set<ConstraintViolation<Object>> violations = violations(
                PostRequest.builder().description(longText()).message(longText()).build());

        assertViolation(violations, "description", "Длина описания не должна превышать 255 символов.");
        assertViolation(violations, "message", "Длина сообщения не должна превышать 255 символов.");
    }

    // Корректные имя, пароль и email — нарушений нет: валидатор не должен
    // ругаться на валидные данные.
    @Test
    void registerRequestAcceptsValidData() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("sergey@example.com")
                .build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустые имя и пароль — для @NotBlank это одно и то же: регистрация
    // без заполненных полей не должна проходить валидацию.
    @Test
    void registerRequestRejectsBlankNameAndPassword() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("")
                .password("  ")
                .email("sergey@example.com")
                .build());

        assertViolation(violations, "name", "Имя не должно быть пустым.");
        assertViolation(violations, "password", "Пароль не должен быть пустым.");
    }

    // Слишком длинные имя и пароль — срабатывает @Size: иначе запись
    // не поместится в колонки varchar(255) базы данных.
    @Test
    void registerRequestRejectsTooLongNameAndPassword() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name(longText())
                .password(longText())
                .email("sergey@example.com")
                .build());

        assertViolation(violations, "name", "Длина имени не должна превышать 255 символов.");
        assertViolation(violations, "password", "Длина пароля не должна превышать 255 символов.");
    }

    // Email без «@» — формат адреса нарушен: срабатывает @Email, чтобы в базу
    // не попал заведомо нерабочий адрес.
    @Test
    void registerRequestRejectsInvalidEmail() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("не-email")
                .build());

        assertViolation(violations, "email", "Email должен быть корректным адресом электронной почты.");
    }

    // Пустой email (строка из одних пробелов) — срабатывает @NotBlank:
    // без адреса письма для восстановления пароля регистрация бессмысленна.
    @Test
    void registerRequestRejectsBlankEmail() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email("   ")
                .build());

        assertViolation(violations, "email", "Email не должен быть пустым.");
    }

    // Слишком длинный email — срабатывает @Size: иначе запись не поместится
    // в колонку varchar(255) базы данных.
    @Test
    void registerRequestRejectsTooLongEmail() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                // Формат email правильный, но длина больше 255: нарушение
                // от @Email не мешает проверить именно @Size.
                .email("a".repeat(250) + "@example.com")
                .build());

        assertViolation(violations, "email", "Длина email не должна превышать 255 символов.");
    }

    // Пустое значение (null) в email: @Email на null не срабатывает (null —
    // «нет значения»), поэтому единственное нарушение по этому полю — от @NotBlank.
    @Test
    void registerRequestRejectsNullEmailOnlyByNotBlank() {
        Set<ConstraintViolation<Object>> violations = violations(RegisterRequest.builder()
                .name("Sergey")
                .password("111")
                .email(null)
                .build());

        assertViolation(violations, "email", "Email не должен быть пустым.");
        Assertions.assertEquals(1, violations.size(),
                "На null-email должно срабатывать только @NotBlank, но нарушения: " + violations);
    }

    // Корректный текст сообщения — нарушений нет: валидатор не должен ругаться
    // на валидные данные.
    @Test
    void sendMessageRequestAcceptsValidText() {
        Set<ConstraintViolation<Object>> violations = violations(
                SendMessageRequest.builder().text("Привет").build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустой текст сообщения (строка из одних пробелов) — срабатывает @NotBlank:
    // сообщение без содержимого отправлять бессмысленно.
    @Test
    void sendMessageRequestRejectsBlankText() {
        Set<ConstraintViolation<Object>> violations = violations(
                SendMessageRequest.builder().text("   ").build());

        assertViolation(violations, "text", "Текст не должен быть пустым.");
    }

    // Слишком длинный текст сообщения — срабатывает @Size: иначе запись
    // не поместится в колонку varchar(255) базы данных.
    @Test
    void sendMessageRequestRejectsTooLongText() {
        Set<ConstraintViolation<Object>> violations = violations(
                SendMessageRequest.builder().text(longText()).build());

        assertViolation(violations, "text", "Длина текста не должна превышать 255 символов.");
    }

    // Корректные id и новый текст сообщения — нарушений нет: валидатор
    // не должен ругаться на валидные данные.
    @Test
    void updateMessageRequestAcceptsValidData() {
        Set<ConstraintViolation<Object>> violations = violations(
                UpdateMessageRequest.builder().id(1L).updatedText("Новый текст").build());

        Assertions.assertTrue(violations.isEmpty(), "Ожидалось отсутствие нарушений, но получены: " + violations);
    }

    // Пустое значение (null) в id сообщения — срабатывает @NotNull: обновлять
    // нечего, если не указан конкретный id.
    @Test
    void updateMessageRequestRejectsNullId() {
        Set<ConstraintViolation<Object>> violations = violations(
                UpdateMessageRequest.builder().id(null).updatedText("Новый текст").build());

        assertViolation(violations, "id", "Id сообщения не должен быть null.");
    }

    // Отрицательный id сообщения — не положительное число: срабатывает @Positive.
    @Test
    void updateMessageRequestRejectsNonPositiveId() {
        Set<ConstraintViolation<Object>> violations = violations(
                UpdateMessageRequest.builder().id(-1L).updatedText("Новый текст").build());

        assertViolation(violations, "id", "Id сообщения должен быть положительным числом.");
    }

    // Пустой новый текст сообщения (строка из одних пробелов) — срабатывает
    // @NotBlank: правка должна содержать текст.
    @Test
    void updateMessageRequestRejectsBlankUpdatedText() {
        Set<ConstraintViolation<Object>> violations = violations(
                UpdateMessageRequest.builder().id(1L).updatedText(" ").build());

        assertViolation(violations, "updatedText", "Новый текст сообщения не должен быть пустым.");
    }

    // Слишком длинный новый текст сообщения — срабатывает @Size: иначе запись
    // не поместится в колонку varchar(255) базы данных.
    @Test
    void updateMessageRequestRejectsTooLongUpdatedText() {
        Set<ConstraintViolation<Object>> violations = violations(
                UpdateMessageRequest.builder().id(1L).updatedText(longText()).build());

        assertViolation(violations, "updatedText", "Длина текста не должна превышать 255 символов.");
    }

    // Строка длиной 256 символов — на один символ длиннее лимита @Size(max=255).
    private String longText() {
        return "a".repeat(256);
    }

    // Хелпер: собирает все нарушения по DTO, чтобы тесты видели полную
    // картину, а не только первое найденное нарушение.
    private Set<ConstraintViolation<Object>> violations(Object dto) {
        return validator.validate(dto);
    }

    // Нарушение ищем по имени поля: сообщения разных полей могут совпадать
    // по тексту, а вот поле — нет. У одного поля бывает несколько нарушений
    // (например, @Email и @Size), поэтому ищем нужное сообщение среди всех.
    private void assertViolation(Set<ConstraintViolation<Object>> violations, String property, String expectedMessage) {
        List<ConstraintViolation<Object>> fieldViolations = violations.stream()
                .filter(v -> property.equals(v.getPropertyPath().toString()))
                .toList();

        Assertions.assertFalse(fieldViolations.isEmpty(),
                "Нарушение для поля '" + property + "' не найдено. Найденные нарушения: " + violations);
        Assertions.assertTrue(fieldViolations.stream().anyMatch(v -> expectedMessage.equals(v.getMessage())),
                "Ожидалось сообщение '" + expectedMessage + "' для поля '" + property
                        + "', но получены нарушения: " + fieldViolations);
    }
}
