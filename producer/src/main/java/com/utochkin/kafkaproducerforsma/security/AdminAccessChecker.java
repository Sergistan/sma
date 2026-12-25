package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.common.entity.Role;
import org.springframework.stereotype.Component;

/**
 * Проверка прав администратора для текущего пользователя.
 * <p>
 * Роль читается ИЗ JWT (claim "role" -> GrantedAuthority в
 * security-контексте), а не из БД: stateless-аутентификация не ходит в базу
 * на каждый запрос, и все проверки прав (эта, @PreAuthorize, правила URL)
 * смотрят на одно и то же значение — расхождение между «роль в токене» и
 * «роль в базе» исключено.
 * <p>
 * Цена решения: смена роли в БД отражается только на новых токенах, то есть
 * после истечения access-токена (30 минут). Для учебного проекта это
 * приемлемо, а взамен уходит лишний запрос в БД на каждый служебный вызов.
 * <p>
 * Раньше эту проверку дублировали три сервиса (User, Chat, Post), и каждый
 * грузил из БД список администраторов. Теперь проверка общая.
 */
// Класс поднимает Spring (компонент-сканирование) и внедряется по типу,
// поэтому прямого new в коде нет - IDE считает класс неиспользуемым.
@Component
public class AdminAccessChecker {

    // Проверяет, что текущий пользователь — администратор; иначе 403.
    public void checkAdminAccess() throws ForbiddenException {
        if (!SecurityUtils.hasRole(Role.ROLE_ADMIN)) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }
}
