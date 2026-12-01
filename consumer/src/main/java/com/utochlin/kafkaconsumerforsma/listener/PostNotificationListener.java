package com.utochlin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostDto;
import com.utochlin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class PostNotificationListener {

    private final PostService postService;

    @KafkaListener(topics = "${sma.kafka.topic-notification-user}")
    public void handlePostNotification(ConsumerRecord<Long, PostDto> record) {
        log.info("Received post notification: authorId = {}, partition = {}, offset = {}",
                record.key(), record.partition(), record.offset());
        postService.notifySubscribersAboutPost(record.key(), record.value());
    }
}
