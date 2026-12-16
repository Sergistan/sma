package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Репозиторий пользователей (только чтение — consumer не изменяет пользователей). */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

}
