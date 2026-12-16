package com.utochkin.kafkaconsumerforsma.services;

import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaconsumerforsma.repositories.ProcessedMessageRepository;
import com.utochkin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochkin.kafkaconsumerforsma.services.impl.PostServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Правила рассылки уведомлений: нет подписчиков — писем нет; null-поля
 * (createdAt, imageLink) не роняют отправку (подставляются «неизвестна»
 * и «нет картинки»); сбой одного адресата
 * не останавливает доставку остальным; повторная доставка того же
 * eventId писем не дублирует (insertIgnore вернул 0); сбой выборки
 * адресатов уходит наружу — Kafka-ретрай повторит событие.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostServiceImplTest {

    private static final Long AUTHOR_ID = 2L;
    private static final String FOLLOWER_EMAIL = "dzaga73i98@gmail.com";
    private static final String EVENT_ID = "event-1";
    // Фикстура повторяет реальный payload producer'а: presigned-ссылка уже
    // лежит в событии (producer/PostServiceImpl.java:189). Пока imageLink в
    // фикстуре был null, ветка «ссылка есть» в unit-тестах не проверялась
    // вовсе, а null-ветка была фоном для всего класса.
    private static final String IMAGE_LINK = "http://localhost:9000/images/uuid_date_picture.jpg";
    private static final String IMAGE_NAME = "uuid_date_picture.jpg";

    @Mock
    private UserRepository userRepository;
    @Mock
    private ProcessedMessageRepository processedMessageRepository;
    @Mock
    private JavaMailSender javaMailSender;
    @Mock
    private PlatformTransactionManager transactionManager;

    private PostServiceImpl postService;
    private PostCreatedEvent postDto;

    @BeforeEach
    void setUp() {
        // TransactionTemplate поверх мока менеджера: транзакция
        // «стартует», callback выполняется, коммит — no-op. БД не нужна.
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        postService = new PostServiceImpl(userRepository, processedMessageRepository,
                javaMailSender, new TransactionTemplate(transactionManager), "test@sma.local");

        postDto = PostCreatedEvent.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58"))
                .description("Description 1")
                .message("Message 1")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_LINK)
                .authorName("Ilya")
                .eventId(EVENT_ID)
                .build();
    }

    // Есть подписчик — письмо уходит ровно один раз, и в тексте есть
    // ссылка на картинку и дата публикации (реальный payload producer'а).
    @Test
    void notifySubscribersAboutPost() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());
        Assertions.assertTrue(Objects.requireNonNull(mailCaptor.getValue().getText()).contains(IMAGE_LINK),
                "Письмо должно содержать ссылку на картинку: " + mailCaptor.getValue().getText());
        Assertions.assertTrue(mailCaptor.getValue().getText().contains("2024-03-19 16:58"),
                "Письмо должно содержать дату публикации: " + mailCaptor.getValue().getText());
    }

    // Нет подписчиков (или автора нет) — писем не будет, без исключений:
    // событие о удалённом авторе не гоняется по ретраям и DLT.
    @Test
    void notifySubscribersAboutPostWhenNoFollowers() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of());

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // null в createdAt/imageLink не роняет формирование письма: вместо
    // пустых значений подставляются «неизвестна» и «нет картинки».
    @Test
    void notifySubscribersAboutPostWithNullFieldsDoesNotFail() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));
        PostCreatedEvent postDtoWithoutDate = PostCreatedEvent.builder()
                .description("Description")
                .message("Message")
                .eventId(EVENT_ID)
                .build();

        Assertions.assertDoesNotThrow(() -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDtoWithoutDate));

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());
        Assertions.assertTrue(Objects.requireNonNull(mailCaptor.getValue().getText()).contains("нет картинки"),
                "Вместо null-ссылки должно быть 'нет картинки': " + mailCaptor.getValue().getText());
        Assertions.assertTrue(mailCaptor.getValue().getText().contains("неизвестна"),
                "Вместо null-даты должно быть 'неизвестна': " + mailCaptor.getValue().getText());
    }

    // Сбой доставки одному адресату не останавливает остальных: оба письма обрабатываются.
    @Test
    void failedEmailDoesNotStopOtherRecipients() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL, "alina@example.com"));
        doAnswer(invocation -> {
            SimpleMailMessage msg = invocation.getArgument(0);
            Assertions.assertNotNull(msg.getTo());
            if (FOLLOWER_EMAIL.equals(msg.getTo()[0])) {
                throw new MailSendException("SMTP недоступно!");
            }
            return null;
        }).when(javaMailSender).send(any(SimpleMailMessage.class));

        Assertions.assertDoesNotThrow(() -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDto));

        verify(javaMailSender, times(2)).send(any(SimpleMailMessage.class));
    }

    // Повторная доставка того же eventId (Kafka at-least-once): insertIgnore
    // вернул 0 — маркер уже стоит, письма не отправляются повторно.
    @Test
    void duplicateEventIdSkipsMailing() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(0);

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
        verify(userRepository, never()).findFollowerEmails(any());
    }

    // Первая обработка события с eventId: маркер пишется, письмо уходит.
    @Test
    void firstEventIdSavesMarkerAndSendsMail() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(processedMessageRepository, times(1)).insertIgnore(EVENT_ID);
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // Событие без eventId (старый формат до outbox) больше не поддерживается:
    // отклоняется целиком — ни маркера дедупа, ни писем.
    @Test
    void nullEventIdSkipsMailing() {
        postDto.setEventId(null);

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(processedMessageRepository, never()).insertIgnore(any());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Пустые/blank email подписчиков отфильтровываются — писем нет.
    @Test
    void blankEmailsAreFilteredOut() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of("   ", ""));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Сбой выборки адресатов уходит наружу: транзакция (и маркер дедупа)
    // откатывается, Kafka-ретрай повторит событие целиком.
    @Test
    void fetchFailurePropagatesForRetry() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenThrow(new DataRetrievalFailureException("DB упал!"));

        Assertions.assertThrows(DataRetrievalFailureException.class,
                () -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDto));

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Тема письма строится из данных пользователя: CR/LF из description
    // вырезаются — header-injection через тему невозможен.
    @Test
    void mailSubjectIsSanitizedAgainstHeaderInjection() {
        when(processedMessageRepository.insertIgnore(EVENT_ID)).thenReturn(1);
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));
        postDto.setDescription("Description\r\nBcc: victim@example.com");

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        String subject = mailCaptor.getValue().getSubject();
        Assertions.assertFalse(subject.contains("\r"),
                "Тема не должна содержать CR: " + subject);
        Assertions.assertFalse(subject.contains("\n"),
                "Тема не должна содержать LF: " + subject);
        // Точная тема: перевод строки схлопывается в один пробел, текст
        // описания сохраняется. Сравнение целиком, а не contains: иначе
        // тест прошёл бы и при склейке «DescriptionBcc: ...».
        Assertions.assertEquals("Заголовок: Description Bcc: victim@example.com", subject);
    }
}
