package com.utochkin.kafkaproducerforsma.sender;

import com.utochkin.common.dto.PostDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class KafkaSenderService {
    private final KafkaTemplate<Long, Object> kafkaTemplate;

    @Value("${sma.kafka.topic-notification-user}")
    private String topic;

    public void send(PostDto post, Long userId) {
        kafkaTemplate.send(topic, userId, post);
    }
}
