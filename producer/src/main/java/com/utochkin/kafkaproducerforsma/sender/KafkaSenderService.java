package com.utochkin.kafkaproducerforsma.sender;

import com.utochkin.common.dto.PostDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

// Имя топика берётся из конфигурации (sma.kafka.topic-notification-user),
// чтобы продюсер и потребитель никогда не разошлись из-за захардкоженной строки.
@Service
@RequiredArgsConstructor
public class KafkaSenderService {
    private final KafkaTemplate<Long, Object> kafkaTemplate;

    @Value("${sma.kafka.topic-notification-user}")
    private String topic;

    // userId используется как ключ сообщения: все события одного автора
    // попадают в одну партицию и сохраняют порядок для потребителя.
    public void send(PostDto post, Long userId) {
        kafkaTemplate.send(topic, userId, post);
    }
}
