package com.utochkin.kafkaproducerforsma.controllers;

import com.utochkin.kafkaproducerforsma.config.AppConfig;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Тесты REST-контроллера пользователей: проверяется работа с заявками
 * в друзья, списки друзей и подписчиков, а также то, что служебная выборка
 * всех пользователей доступна только администратору.
 * Гарантия: правила дружбы и отписки отражаются в ожидаемых статусах
 * (201/200 для успеха, 400 для нарушения правил, 403 для чужой сущности),
 * а список пользователей не утекает к обычному пользователю.
 */
@WebMvcTest(controllers = UserController.class)
@ExtendWith(MockitoExtension.class)
@Import(AppConfig.class)
class UserControllerTest {
    private MockMvc mvc;
    @MockBean
    private UserService userService;
    // Слайс @WebMvcTest не создаёт настоящий JwtTokenProvider (нет его зависимостей),
    // поэтому мокаем — фильтр получит его и не будет ломать контекст.
    @MockBean
    private JwtTokenProvider jwtTokenProvider;
    @MockBean
    private MinioClient rustfsClient;
    @Autowired
    private WebApplicationContext context;

    // Сборка MockMvc перед каждым тестом: подключается Spring Security, чтобы
    // роли из @WithMockUser действительно проверялись на эндпоинтах.
    @BeforeEach
    void beforeTest() {
        mvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .alwaysDo(print())
                .build();
    }

    // Отправка заявки в друзья возвращает 201 и id отправителя: клиенту
    // нужно подтверждение, что заявка создана и ждёт ответа.
    @Test
    @WithMockUser(roles = "USER")
    void sendFriendRequest() throws Exception {
        Long recipientId = 2L;
        Long requesterId = 1L;

        when(userService.sendFriendRequest(recipientId)).thenReturn(requesterId);

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/users/" + recipientId + "/friend-requests"))
                .andExpect(status().isCreated())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 1 отправил заявку в друзья пользователю с id = 2"));
    }

    // Заявка самому себе отклоняется с 400: правило «нельзя дружить с собой»
    // должно работать на сервере, а не только в интерфейсе.
    @Test
    @WithMockUser(roles = "USER")
    void sendFriendRequestBadInputDataExceptionRequestToYourself() throws Exception {
        doThrow(new BadInputDataException("Нельзя отправить заявку самому себе")).when(userService).sendFriendRequest(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/users/2/friend-requests"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Нельзя отправить заявку самому себе"));
    }


    // Повторная заявка к уже другу отклоняется с 400: обличение дружбы
    // должно возвращаться в понятном виде, а не падать с ошибкой БД.
    @Test
    @WithMockUser(roles = "USER")
    void sendFriendRequestBadInputDataExceptionAlreadyHaveFriend() throws Exception {
        doThrow(new BadInputDataException("Пользователь с id = 1 уже дружит с пользователем с id = 2")).when(userService).sendFriendRequest(any());

        mvc.perform(MockMvcRequestBuilders
                        .post("/api/v1/users/2/friend-requests"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Пользователь с id = 1 уже дружит с пользователем с id = 2"));
    }

    // Принятие заявки в друзья возвращает 200 и id принявшего: после этого
    // пользователи становятся друзьями и видят общий список друзей.
    @Test
    @WithMockUser(roles = "USER")
    void acceptFriendRequest() throws Exception {
        Long requesterId = 1L;
        Long accepterId = 2L;

        when(userService.acceptFriendRequest(requesterId)).thenReturn(accepterId);

        mvc.perform(MockMvcRequestBuilders
                        .put("/api/v1/users/" + requesterId + "/friend-requests"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 2 принял заявку в друзья от пользователя с id = 1"));
    }

    // Принятие несуществующей заявки даёт 400 с текстом ошибки: клиенту
    // нужно знать, что заявка уже неактуальна, а не получить пустой успех.
    @Test
    @WithMockUser(roles = "USER")
    void acceptFriendRequestBadInputDataException() throws Exception {
        doThrow(new BadInputDataException("Пользователь с id = 2 уже дружит с пользователем с id = 1")).when(userService).acceptFriendRequest(any());

        mvc.perform(MockMvcRequestBuilders
                        .put("/api/v1/users/1/friend-requests"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Пользователь с id = 2 уже дружит с пользователем с id = 1"));
    }

    // Отклонение заявки в друзья возвращает 200 и id отклонившего: заявка
    // закрывается, и клиент может убрать её из списка.
    @Test
    @WithMockUser(roles = "USER")
    void rejectFriendRequest() throws Exception {
        Long requesterId = 1L;
        Long rejecterId = 2L;

        when(userService.rejectFriendRequest(requesterId)).thenReturn(rejecterId);

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/" + requesterId + "/friend-requests"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 2 отклонил заявку в друзья от пользователя с id = 1"));
    }

    // Отклонение несуществующей заявки даёт 400 с текстом ошибки: клиенту
    // нужно знать, что заявка уже обработана, а не получить пустой успех.
    @Test
    @WithMockUser(roles = "USER")
    void rejectFriendRequestBadInputDataException() throws Exception {
        doThrow(new BadInputDataException("Пользователь с id = 2 уже принял заявку пользователя с id = 1")).when(userService).rejectFriendRequest(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/1/friend-requests"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Пользователь с id = 2 уже принял заявку пользователя с id = 1"));
    }

    // Отписка от пользователя возвращает 200 и id отписавшегося: подписка
    // снимается, и пользователь больше не попадает в ленту этого профиля.
    @Test
    @WithMockUser(roles = "USER")
    void unfollowUser() throws Exception {
        Long userId = 2L;
        Long unfollowerId = 1L;

        when(userService.unfollowUser(userId)).thenReturn(unfollowerId);

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/me/following/" + userId))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 1 отписался от пользователя с id = 2"));
    }

    // Отписка, когда подписки нет, даёт 400: повторная отписка — это ошибка
    // запроса, а не успешная операция.
    @Test
    @WithMockUser(roles = "USER")
    void unfollowUserBadInputDataException() throws Exception {
        doThrow(new BadInputDataException("Пользователь с id = 1 не подписан на пользователя с id = 2")).when(userService).unfollowUser(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/me/following/2"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Пользователь с id = 1 не подписан на пользователя с id = 2"));
    }

    // Удаление из друзей возвращает 200 и id инициатора: дружба разрывается,
    // и оба пользователя больше не видят друг друга в списке друзей.
    @Test
    @WithMockUser(roles = "USER")
    void deleteFriend() throws Exception {
        Long friendId = 2L;
        Long initiatorId = 1L;

        when(userService.deleteFriend(friendId)).thenReturn(initiatorId);

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/" + friendId + "/friends"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Пользователь с id = 1 удалил из друзей пользователя с id = 2"));
    }

    // Удаление несуществующего друга даёт 400 с текстом ошибки: клиенту
    // нужно знать, что удалять было нечего.
    @Test
    @WithMockUser(roles = "USER")
    void deleteFriendBadInputDataException() throws Exception {
        doThrow(new BadInputDataException("У пользователя с id = 1 нет друга с id = 2")).when(userService).deleteFriend(any());

        mvc.perform(MockMvcRequestBuilders
                        .delete("/api/v1/users/2/friends"))
                .andExpect(status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("У пользователя с id = 1 нет друга с id = 2"));
    }

    // Выборка всех пользователей доступна только администратору: это служебный
    // эндпоинт, обычному пользователю он показываться не должен.
    @Test
    @WithMockUser(roles = "ADMIN")
    void getAllUsers() throws Exception {
        UserResponse userDto1 = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        List<UserResponse> userDtoList = List.of(userDto1, userDto2);

        when(userService.getAllUsers(any())).thenReturn(userDtoList);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].email").value("sergistan.utochkin@yandex.ru"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].name").value("Ilya"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].email").value("dzaga73i98@gmail.com"));
    }

    // Запрос всех пользователей обычным пользователем отклоняется с 403: роли
    // разграничиваются на уровне эндпоинта, а не только в интерфейсе.
    @Test
    @WithMockUser(roles = "USER")
    void getAllUsersNotAdmin() throws Exception {
        UserResponse userDto1 = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        List<UserResponse> userDtoList = List.of(userDto1, userDto2);

        when(userService.getAllUsers(any())).thenReturn(userDtoList);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users"))
                .andExpect(status().isForbidden());
    }

    // Поиск id пользователя по имени возвращает сам id: клиенту нужно
    // узнать идентификатор, чтобы открыть профиль по имени.
    @Test
    @WithMockUser(roles = "USER")
    void getUserIdByUsername() throws Exception {
        String username = "Sergey";
        Long userId = 1L;

        when(userService.getUserIdByUsername(username)).thenReturn(userId);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/id-by-username")
                        .param("username", username))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.id").value(1));
    }

    // Неизвестное имя пользователя даёт 404 с текстом ошибки: клиенту нужно
    // отличить «нет такого пользователя» от пустого успешного ответа.
    @Test
    @WithMockUser(roles = "USER")
    void getUserIdByUsernameWhenUserNotFound() throws Exception {
        doThrow(new UserNotFoundException()).when(userService).getUserIdByUsername(any());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/id-by-username")
                        .param("username", "Sergey"))
                .andExpect(status().isNotFound())
                .andExpect(MockMvcResultMatchers.jsonPath("$.messageError").value("Ошибка: пользователь не найден!"));
    }

    // Список друзей текущего пользователя отдаётся постранично: клиент
    // показывает их в блоке «Друзья» профиля.
    @Test
    @WithMockUser(roles = "USER")
    void getFriendsOfCurrentUser() throws Exception {
        UserResponse userDto1 = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        List<UserResponse> userDtoList = List.of(userDto1, userDto2);

        when(userService.getFriendsOfCurrentUser(PageRequest.of(0, 10))).thenReturn(userDtoList);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/me/friends"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].email").value("sergistan.utochkin@yandex.ru"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].name").value("Ilya"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].email").value("dzaga73i98@gmail.com"));
    }

    // Явные page/size прокидываются в сервис как Pageable: без этого пагинация
    // списка друзей работала бы только на первой странице по умолчанию.
    @Test
    @WithMockUser(roles = "USER")
    void getFriendsOfCurrentUserWithParams() throws Exception {
        when(userService.getFriendsOfCurrentUser(PageRequest.of(2, 5))).thenReturn(Collections.emptyList());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/me/friends")
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$").isEmpty());
    }

    // Отсутствие друзей даёт пустой список, а не ошибку: это штатное
    // состояние профиля, клиент должен отрисовать его без сбоя.
    @Test
    @WithMockUser(roles = "USER")
    void getFriendsOfCurrentUserWhenNoFriends() throws Exception {
        when(userService.getFriendsOfCurrentUser(PageRequest.of(0, 10))).thenReturn(Collections.emptyList());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/me/friends"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$").isEmpty());
    }

    // Список подписчиков текущего пользователя отдаётся постранично: клиент
    // показывает их в блоке «Подписчики» профиля.
    @Test
    @WithMockUser(roles = "USER")
    void getFollowersOfCurrentUser() throws Exception {
        UserResponse userDto1 = UserResponse.builder()
                .id(1L)
                .name("Sergey")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        UserResponse userDto2 = UserResponse.builder()
                .id(2L)
                .name("Ilya")
                .email("dzaga73i98@gmail.com")
                .build();

        List<UserResponse> userDtoList = List.of(userDto1, userDto2);

        when(userService.getFollowersOfCurrentUser(PageRequest.of(0, 10))).thenReturn(userDtoList);

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/me/followers"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].id").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].name").value("Sergey"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[0].email").value("sergistan.utochkin@yandex.ru"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].id").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].name").value("Ilya"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.[1].email").value("dzaga73i98@gmail.com"));
    }

    // Отсутствие подписчиков даёт пустой список, а не ошибку: это штатное
    // состояние профиля, клиент должен отрисовать его без сбоя.
    @Test
    @WithMockUser(roles = "USER")
    void getFollowersOfCurrentUserWhenNoFollowers() throws Exception {
        when(userService.getFollowersOfCurrentUser(PageRequest.of(0, 10))).thenReturn(Collections.emptyList());

        mvc.perform(MockMvcRequestBuilders
                        .get("/api/v1/users/me/followers"))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$").isEmpty());
    }
}
