package com.utochkin.kafkaproducerforsma.utils;

import com.utochkin.kafkaproducerforsma.models.ChatParticipant;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Сборка строк участия для юнит-тестов: участники чата со статусом ACTIVE.
 * В юнит-тестах Hibernate нет, поэтому ссылка на сам чат в строке участия
 * не нужна — в интеграционных тестах чат собирается через
 * Chat.addParticipant, чтобы в базу ушли корректные внешние ключи.
 *
 * Гарантия класса: все тесты получают одинаковый набор ACTIVE-участников,
 * собранный в одном месте, без расхождений между наборами данных.
 */
public final class ChatFixtures {

    // Приватный конструктор: класс — только набор статических фабрик,
    // создавать его экземпляры незачем.
    private ChatFixtures() {
    }

    // Строки участия пользователей в чате.
    public static Set<ChatParticipant> participants(User... users) {
        return Arrays.stream(users)
                .map(user -> ChatParticipant.builder()
                        .user(user)
                        .status(ParticipantStatus.ACTIVE)
                        .build())
                .collect(Collectors.toCollection(HashSet::new));
    }
}
