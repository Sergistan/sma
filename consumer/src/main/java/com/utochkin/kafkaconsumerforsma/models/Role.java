package com.utochkin.kafkaconsumerforsma.models;

/**
 * Роль пользователя: обычный пользователь или администратор.
 *
 * Значения хранятся в БД строками с префиксом ROLE_ — так их понимает
 * Spring Security на стороне producer'а.
 */
public enum Role {
    // Обычный пользователь: доступны только базовые операции.
    ROLE_USER,
    // Администратор: доступны расширенные права.
    ROLE_ADMIN
}
