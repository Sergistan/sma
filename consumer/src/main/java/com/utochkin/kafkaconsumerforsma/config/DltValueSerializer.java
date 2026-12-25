package com.utochkin.kafkaconsumerforsma.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.Serializer;

import java.nio.charset.StandardCharsets;

/**
 * Сериализатор значения для DLT-топика.
 * <p>
 * В DLT попадают два вида значения: объект события (когда обработчик
 * упал с бизнес-ошибкой) и «сырые» байты записи, которую не удалось
 * разобрать как PostCreatedOrChangeEvent (когда упала десериализация).
 * <p>
 * Объект уходит в JSON (его читает человек в Kafdrop), байты — как есть:
 * так в DLT остаётся ровно то, что пришло в брокер.
 */
public class DltValueSerializer implements Serializer<Object> {

    private final ObjectMapper objectMapper;

    // Метод findAndRegisterModules подключает JavaTimeModule: без него
    // LocalDateTime в событии не сериализуется обычным ObjectMapper.
    public DltValueSerializer() {
        this(new ObjectMapper().findAndRegisterModules());
    }

    // Конструктор с готовым ObjectMapper: позволяет подменить маппер в тестах
    // и не создавать новый для каждого сериализатора.
    public DltValueSerializer(final ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    // Значение для DLT: объект уходит в JSON (его читает человек в Kafdrop),
    // байты и строки — как есть, чтобы в DLT осталось ровно то, что пришло
    // в брокер.
    @Override
    public byte[] serialize(final String topic, final Object data) {
        if (data == null) {
            return null;
        }
        if (data instanceof byte[] bytes) {
            // Запись не разобралась: сохраняем исходные байты как есть.
            return bytes;
        }
        if (data instanceof String text) {
            return text.getBytes(StandardCharsets.UTF_8);
        }
        try {
            return objectMapper.writeValueAsBytes(data);
        } catch (JsonProcessingException e) {
            throw new SerializationException("Не удалось сериализовать значение для DLT", e);
        }
    }
}
