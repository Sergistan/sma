package com.utochlin.kafkaconsumerforsma.services.impl;


import com.utochkin.common.dto.PostDto;
import com.utochlin.kafkaconsumerforsma.exceptions.UserNotFoundException;
import com.utochlin.kafkaconsumerforsma.models.User;
import com.utochlin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochlin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    @Value("${spring.mail.username}")
    private String from;

    private final UserRepository userRepository;
    private final JavaMailSender javaMailSender;

    /**
     * Рассылает уведомление о новом посте подписчикам автора.
     * Каждый адресат изолирован: сбой доставки на один email логируется
     * и пропускается, остальные подписчики всё равно получают письмо.
     */
    @Transactional(readOnly = true)
    @Override
    public void notifySubscribersAboutPost(Long authorId, PostDto postDto) {
        log.info("New post notification for subscribers of user id = {}", authorId);

        Set<User> followers = listFollowersOfUser(authorId);
        if (followers.isEmpty()) {
            log.info("User id = {} has no followers, notification skipped", authorId);
            return;
        }
        List<String> emails = followers.stream()
                .map(User::getEmail)
                .filter(email -> email != null && !email.isBlank())
                .toList();
        if (emails.isEmpty()) {
            log.info("Followers of user id = {} have no emails, notification skipped", authorId);
            return;
        }
        postEmailFollowersOfUser(emails, postDto);
    }

    @Transactional(readOnly = true)
    public Set<User> listFollowersOfUser(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        return user.getFollowers();
    }

    public void postEmailFollowersOfUser(List<String> emails, PostDto postDto) {
        for (String email : emails) {
            try {
                SimpleMailMessage mailMessage = new SimpleMailMessage();
                mailMessage.setFrom(from);
                mailMessage.setTo(email);
                // Тема письма строится из пользовательских данных: sanitize
                // вырезает CR/LF, чтобы исключить header-injection.
                mailMessage.setSubject("Заголовок: " + sanitize(postDto.getDescription()));
                mailMessage.setText("Новое сообщение по подписке. " +
                        System.lineSeparator() + "Сообщение: " + postDto.getMessage() +
                        System.lineSeparator() + "Ссылка на картинку: " + nullSafe(postDto.getImageLink())
                        + System.lineSeparator() + "Дата публикации: " +
                        (postDto.getCreatedAt() != null
                                ? postDto.getCreatedAt().toString().replace("T", " ")
                                : "неизвестна"));
                javaMailSender.send(mailMessage);
            } catch (MailException e) {
                log.error("Failed to send notification to {}: {}", email, e.getMessage());
            }
        }
    }

    private String sanitize(String value) {
        return value != null ? value.replaceAll("[\r\n]", " ") : "без описания";
    }

    private String nullSafe(String value) {
        return value != null ? value : "нет картинки";
    }
}
