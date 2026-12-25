package com.utochkin.kafkaconsumerforsma.config;

import org.apache.kafka.common.serialization.Serializer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Сериализатор ключа для DLT-топика.
 * <p>
 * В DLT попадают два вида ключей: обычный ключ записи (Long — id автора
 * поста) и «сырые» байты ключа записи, которую не удалось разобрать
 * (byte[]). Стандартный LongSerializer на byte[] падал бы с
 * ClassCastException, и такая запись исчезала бы из очереди молча.
 * <p>
 * Здесь оба вида приводятся к байтам явно.
 */
public class DltKeySerializer implements Serializer<Object> {

    // Ключ приводится к байтам в двух случаях: Long — 8 байт big-endian (так
    // его ждёт LongDeserializer в DLT), byte[] — как есть, иначе неразбираемый
    // ключ записи потерялся бы.
    @Override
    public byte[] serialize(final String topic, final Object data) {
        if (data == null) {
            return null;
        }
        if (data instanceof byte[] bytes) {
            // Ключ не удалось разобрать: сохраняем исходные байты как есть.
            return bytes;
        }
        if (data instanceof Long value) {
            return ByteBuffer.allocate(Long.BYTES).putLong(value).array();
        }
        return String.valueOf(data).getBytes(StandardCharsets.UTF_8);
    }
}
