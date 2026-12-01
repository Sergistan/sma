package com.utochlin.kafkaconsumerforsma.services;

import com.utochkin.common.dto.PostDto;
import com.utochlin.kafkaconsumerforsma.models.ProcessedMessage;
import com.utochlin.kafkaconsumerforsma.models.Role;
import com.utochlin.kafkaconsumerforsma.models.User;
import com.utochlin.kafkaconsumerforsma.repositories.ProcessedMessageRepository;
import com.utochlin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochlin.kafkaconsumerforsma.services.impl.PostServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;

/**
 * Правила рассылки уведомлений: нет подписчиков — писем нет; null-поля
 * (createdAt, imageLink) не роняют отправку; сбой одного адресата
 * не останавливает доставку остальным; повторная доставка того же
 * eventId писем не дублирует (идемпотентность).
 */
@ExtendWith(MockitoExtension.class)
class PostServiceImplTest {

    @InjectMocks
    private PostServiceImpl postService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProcessedMessageRepository processedMessageRepository;
    @Mock
    private JavaMailSender javaMailSender;
    private User user1;
    private User user2;
    private PostDto postDto;

    @BeforeEach
    void setUp() {
        user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        postDto = PostDto.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58"))
                .description("Description 1")
                .message("Message 1")
                .authorName(user2.getName())
                .build();
    }

    // Есть подписчик — письмо уходит ровно один раз.
    @Test
    void notifySubscribersAboutPost() {
        user2.setFollowers(Set.of(user1));

        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        postService.notifySubscribersAboutPost(user2.getId(), postDto);

        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // Нет подписчиков — писем не будет.
    @Test
    void notifySubscribersAboutPostWhenNoFollowers() {
        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        postService.notifySubscribersAboutPost(user2.getId(), postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // null в createdAt/imageLink не роняет формирование письма.
    @Test
    void notifySubscribersAboutPostWithNullCreatedAtDoesNotFail() {
        user2.setFollowers(Set.of(user1));
        PostDto postDtoWithoutDate = PostDto.builder()
                .description("Description")
                .message("Message")
                .build();

        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertDoesNotThrow(
                () -> postService.notifySubscribersAboutPost(user2.getId(), postDtoWithoutDate));

        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // Сбой доставки одному адресату не останавливает остальных: оба письма обрабатываются.
    @Test
    void failedEmailDoesNotStopOtherRecipients() {
        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .email("alina@example.com")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();
        user2.setFollowers(Set.of(user1, user3));

        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));
        Mockito.doAnswer(invocation -> {
            SimpleMailMessage msg = invocation.getArgument(0);
            if (user1.getEmail().equals(msg.getTo()[0])) {
                throw new MailSendException("SMTP unavailable");
            }
            return null;
        }).when(javaMailSender).send(any(SimpleMailMessage.class));

        Assertions.assertDoesNotThrow(
                () -> postService.notifySubscribersAboutPost(user2.getId(), postDto));

        verify(javaMailSender, times(2)).send(any(SimpleMailMessage.class));
    }

    // Повторная доставка того же eventId (Kafka at-least-once): маркер
    // уже существует -> письма не отправляются повторно.
    @Test
    void duplicateEventIdSkipsMailing() {
        user2.setFollowers(Set.of(user1));
        postDto.setEventId("dup-event-1");

        // saveAndFlush уже бросал DataIntegrityViolationException -> дубль.
        Mockito.when(processedMessageRepository.saveAndFlush(any(ProcessedMessage.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        postService.notifySubscribersAboutPost(user2.getId(), postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Первая обработка события с eventId: маркер пишется, письмо уходит.
    @Test
    void firstEventIdSavesMarkerAndSendsMail() {
        user2.setFollowers(Set.of(user1));
        postDto.setEventId("new-event-1");

        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));
        Mockito.when(processedMessageRepository.saveAndFlush(any(ProcessedMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        postService.notifySubscribersAboutPost(user2.getId(), postDto);

        verify(processedMessageRepository, times(1)).saveAndFlush(any(ProcessedMessage.class));
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // Событие без eventId (старый формат до outbox) — легаси-режим без дедупа.
    @Test
    void nullEventIdSendsMailWithoutDedup() {
        user2.setFollowers(Set.of(user1));
        postDto.setEventId(null);

        Mockito.when(userRepository.findById(user2.getId())).thenReturn(Optional.of(user2));

        postService.notifySubscribersAboutPost(user2.getId(), postDto);

        verify(processedMessageRepository, never()).saveAndFlush(any());
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }
}
