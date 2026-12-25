package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.common.entity.User;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Текущий аутентифицированный пользователь. Общий компонент сервисов
 * (User/Chat/Post) вместо дублирующихся приватных хелперов currentUser():
 * имя берётся из security-контекста, сущность — из БД.
 */
// Класс поднимает Spring (компонент-сканирование) и внедряется по типу,
// поэтому прямого new в коде нет - IDE считает класс неиспользуемым.
@Component
@RequiredArgsConstructor
public class CurrentUserProvider {

    private final UserRepository userRepository;

    // Текущий пользователь; 404, если его нет в БД.
    public User currentUser() {
        return userRepository.findByName(SecurityUtils.currentUsername()).orElseThrow(UserNotFoundException::new);
    }
}
