package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Проверка прав администратора для текущего пользователя.
 * Раньше эту проверку дублировали три сервиса (User, Chat, Post), и каждый
 * грузил из БД весь список имён администраторов. Теперь проверка общая
 * и сводится к одному запросу exists по имени и роли.
 */
@Component
@RequiredArgsConstructor
public class AdminAccessChecker {

    private final UserRepository userRepository;

    // Проверяет, что текущий пользователь — администратор; иначе 403.
    public void checkAdminAccess() throws ForbiddenException {
        String username = SecurityUtils.currentUsername();
        if (!userRepository.existsByNameAndRole(username, Role.ROLE_ADMIN)) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }
}
