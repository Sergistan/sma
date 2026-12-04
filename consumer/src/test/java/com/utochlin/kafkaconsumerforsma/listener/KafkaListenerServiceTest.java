package com.utochlin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostDto;
import com.utochlin.kafkaconsumerforsma.models.User;
import com.utochlin.kafkaconsumerforsma.utils.BaseSpringTestFull;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.mockito.Mockito.verify;

/**
 * Интеграционный тест (testcontainers): сообщение реально проходит через
 * Kafka и попадает в листенер. Контейнер слушателя в тестах отключён
 * (auto-startup=false), поэтому handlePostNotification вызывается вручную.
 */
@Transactional
public class KafkaListenerServiceTest extends BaseSpringTestFull {

    @Autowired
    private PostNotificationListener listener;

    // SMTP замокан: тест не ходит в реальную почту (яндекс-кредиты не нужны,
    // тест не зависит от доступности ящика), но содержимое письма проверяется.
    @MockBean
    private JavaMailSender javaMailSender;

    // Сообщение проходит полный путь Kafka -> листенер -> письмо подписчику.
    // PostDto заполнен целиком: раньше @JsonProperty(READ_ONLY) вырезал
    // imageLink/createdAt при десериализации, и письмо приходило без ссылки
    // на картинку и даты публикации — assertEquals и проверки текста письма
    // ловят возврат такой регрессии.
    @Test
    void listen() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        // createdAt — целая минута: формат PostDto "yyyy-MM-dd HH:mm"
        // обрезает секунды, иначе объект после круга через Kafka не равен исходному.
        PostDto postDto = PostDto.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .imageName("uuid <date> picture.jpg")
                .imageLink("http://localhost:9000/images/uuid_date_picture.jpg")
                .createdAt(LocalDateTime.of(2024, 3, 19, 16, 58))
                .authorName("Sergey")
                .eventId("7fa3c6f2-8dee-4eff-aa0b-48e4f4a4c0ef")
                .build();

        send(postDto, user.getId());

        ConsumerRecord<Long, PostDto> actual = readOutboundMessage("topic-notification-user");

        listener.handlePostNotification(actual);

        Assertions.assertEquals(user.getId(), actual.key());
        Assertions.assertEquals(postDto, actual.value());

        // Письмо ушло подписчику Sergey (Ilya из initscript.sql) и содержит
        // ссылку на картинку и дату публикации.
        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        SimpleMailMessage sent = mailCaptor.getValue();
        Assertions.assertEquals("dzaga73i98@gmail.com", sent.getTo()[0]);
        Assertions.assertTrue(sent.getText().contains("http://localhost:9000/images/uuid_date_picture.jpg"),
                "Письмо должно содержать ссылку на картинку: " + sent.getText());
        Assertions.assertTrue(sent.getText().contains("2024-03-19 16:58"),
                "Письмо должно содержать дату публикации: " + sent.getText());
    }
}
