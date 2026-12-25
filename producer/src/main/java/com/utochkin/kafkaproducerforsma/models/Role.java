package com.utochkin.kafkaproducerforsma.models;

/**
 * Роль пользователя: обычный пользователь или администратор.
 */
public enum Role {

    // Обычный пользователь: доступны только базовые операции.
    ROLE_USER,

    // Администратор: доступны расширенные права.
    ROLE_ADMIN
}
