package com.utochkin.kafkaconsumerforsma.config;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import org.apache.kafka.common.errors.SerializationException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * Сериализаторы DLT-топика: проверяем, что ключ и тело записи, попавшей
 * в мёртвую очередь, сохраняются без потерь.
 * <p>
 * В мёртвую очередь попадают два вида данных: обычный объект события
 * (обработчик упал с бизнес-ошибкой) и «сырые» байты записи, которую
 * не удалось разобрать. Стандартные сериализаторы на байтах падали бы —
 * и такая запись исчезала бы из очереди молча.
 * <p>
 * Гарантия класса: запись, дошедшая до DLT, читается целиком (ключ и тело),
 * а значение, которое не поддаётся сериализации, роняет публикацию наружу,
 * а не пропадает тихо.
 */
class DltSerializersTest {

    private final DltKeySerializer keySerializer = new DltKeySerializer();
    private final DltValueSerializer valueSerializer = new DltValueSerializer();

    // Пустые ключ и значение (null) — сериализатор возвращает null.
    @Test
    void nullDataSerializesToNull() {
        Assertions.assertNull(keySerializer.serialize("topic", null));
        Assertions.assertNull(valueSerializer.serialize("topic", null));
    }

    // Обычный ключ записи — id автора (Long): пишется восемью байтами,
    // как его ожидает LongDeserializer.
    @Test
    void longKeySerializesToEightBytes() {
        byte[] bytes = keySerializer.serialize("topic", 999L);

        Assertions.assertEquals(8, bytes.length);
        Assertions.assertEquals(999L, ByteBuffer.wrap(bytes).getLong());
    }

    // Ключ, который не удалось разобрать, приходит сырыми байтами: они
    // сохраняются как есть (иначе LongSerializer упал бы).
    @Test
    void rawByteArrayKeyIsKeptAsIs() {
        byte[] raw = "not-a-number".getBytes(StandardCharsets.UTF_8);

        Assertions.assertArrayEquals(raw, keySerializer.serialize("topic", raw));
    }

    // Прочие типы ключа приводятся к строке: лучше читаемый DLT, чем
    // потерянная запись.
    @Test
    void otherKeyTypesSerializeAsText() {
        Assertions.assertArrayEquals("42".getBytes(StandardCharsets.UTF_8),
                keySerializer.serialize("topic", 42));
    }

    // Сырые байты значения сохраняются как есть — в DLT остаётся ровно то,
    // что пришло в брокер.
    @Test
    void rawByteArrayValueIsKeptAsIs() {
        byte[] raw = "not-a-post-created-event".getBytes(StandardCharsets.UTF_8);

        Assertions.assertArrayEquals(raw, valueSerializer.serialize("topic", raw));
    }

    // Объект события уходит в JSON: его читает человек в Kafdrop.
    @Test
    void eventValueIsSerializedAsJson() {
        PostCreatedOrChangeEvent event = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Description")
                .message("Message")
                .authorName("Sergey")
                .eventId("event-1")
                .createdAt(LocalDateTime.of(2024, 3, 19, 16, 58))
                .build();

        String json = new String(valueSerializer.serialize("topic", event), StandardCharsets.UTF_8);

        Assertions.assertTrue(json.contains("\"eventId\":\"event-1\""), "Ожидался JSON события: " + json);
        Assertions.assertTrue(json.contains("\"description\":\"Description\""), "Ожидался JSON события: " + json);
    }

    // Строка уходит как есть, без JSON-кавычек: это «сырое» значение.
    @Test
    void stringValueIsSerializedAsText() {
        Assertions.assertArrayEquals("not-a-post-created-event".getBytes(StandardCharsets.UTF_8),
                valueSerializer.serialize("topic", "not-a-post-created-event"));
    }

    // Объект, который Jackson не может превратить в JSON, — не должен
    // ронять публикацию в DLT тихо: ошибка уходит наружу.
    @Test
    void unserializableValueThrowsSerializationException() {
        Assertions.assertThrows(SerializationException.class,
                () -> valueSerializer.serialize("topic", new Broken()));
    }

    // Объект, чей getter бросает исключение, — классический случай
    // несериализуемого значения.
    static class Broken {
        // Getter падает: так выглядит значение, которое Jackson не может
        // превратить в JSON, — публикация в DLT обязана упасть наружу.
        // Jackson вызывает getter по рефлексии, поэтому IDE не видит
        // использования метода — отключаем это предупреждение.
        @SuppressWarnings("unused")
        public String getValue() {
            throw new IllegalStateException("Нельзя прочитать");
        }
    }
}
