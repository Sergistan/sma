package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.response.ActionResponse;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.dto.response.IdResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST-контроллер пользователей: дружба, подписки, списки.
 * Список всех пользователей доступен только администратору (@PreAuthorize).
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Эндпоинты пользователей", description = "API пользователей")
public class UserController {

    private final UserService userService;

    // Отправитель берётся из JWT, а получатель — из пути: заявку самому себе
    // отправить нельзя, сервис вернёт 400.
    @PostMapping("/{recipientId}/friend-requests")
    @Operation(summary = "Отправка заявки «добавить в друзья» получателю")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Заявка отправлена", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пользователь с id = 1 отправил заявку в друзья пользователю с id = 2\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (заявка самому себе, уже дружат)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> sendFriendRequest(@PathVariable @Parameter(name = "recipientId", description = "ID пользователя, которому отправляется заявка «добавить в друзья»",
                                                         in = ParameterIn.PATH, example = "2") Long recipientId) {
        Long requesterId = userService.sendFriendRequest(recipientId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new ActionResponse(requesterId, String.format("Пользователь с id = %s отправил заявку в друзья пользователю с id = %s", requesterId, recipientId)));
    }

    // Принятие заявки делает пользователей друзьями и взаимными подписчиками;
    // id принявшего берётся из JWT, id отправителя — из пути.
    @PutMapping("/{requesterId}/friend-requests")
    @Operation(summary = "Принятие заявки «добавить в друзья»")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Заявка принята", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 2, \"message\": \"Пользователь с id = 2 принял заявку в друзья от пользователя с id = 1\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (нет заявки, уже дружат)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> acceptFriendRequest(@PathVariable @Parameter(name = "requesterId", description = "ID пользователя, отправившего заявку «добавить в друзья»",
            in = ParameterIn.PATH, example = "1") Long requesterId) {
        Long accepterId = userService.acceptFriendRequest(requesterId);
        return ResponseEntity.ok(new ActionResponse(accepterId, String.format("Пользователь с id = %s принял заявку в друзья от пользователя с id = %s", accepterId, requesterId)));
    }

    // Отказ не отменяет подписку: отправитель остаётся подписчиком,
    // в друзья он не попал.
    @DeleteMapping("/{requesterId}/friend-requests")
    @Operation(summary = "Отклонение заявки «добавить в друзья»")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Заявка отклонена", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 2, \"message\": \"Пользователь с id = 2 отклонил заявку в друзья от пользователя с id = 1\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (нет заявки, заявка уже принята)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> rejectFriendRequest(@PathVariable @Parameter(name = "requesterId", description = "ID пользователя, отправившего заявку «добавить в друзья»",
            in = ParameterIn.PATH, example = "1") Long requesterId) {
        Long rejecterId = userService.rejectFriendRequest(requesterId);
        return ResponseEntity.ok(new ActionResponse(rejecterId, String.format("Пользователь с id = %s отклонил заявку в друзья от пользователя с id = %s", rejecterId, requesterId)));
    }

    // Отписка разрывает и дружбу: друзья — взаимные подписчики, а общий чат
    // удаляется событием уже после коммита транзакции.
    @DeleteMapping("/me/following/{userId}")
    @Operation(summary = "Отписка текущего пользователя от указанного")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Отписка выполнена", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пользователь с id = 1 отписался от пользователя с id = 2\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (нет подписки)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> unfollowUser(@PathVariable @Parameter(name = "userId", description = "ID пользователя, от которого отписывается текущий пользователь",
                                                    in = ParameterIn.PATH, example = "2") Long userId) {
        Long unfollowerId = userService.unfollowUser(userId);
        return ResponseEntity.ok(new ActionResponse(unfollowerId, String.format("Пользователь с id = %s отписался от пользователя с id = %s", unfollowerId, userId)));
    }

    // Удаление друга снимает и подписку инициатора, при этом подписка
    // удалённого друга сохраняется; общий чат удаляется событием после коммита.
    @DeleteMapping("/{friendId}/friends")
    @Operation(summary = "Удаление пользователя из друзей (одновременно происходит отписка инициатора, при этом пользователь, который был удален все еще подписан на бывшего друга)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Друг удалён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пользователь с id = 1 удалил из друзей пользователя с id = 2\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (нет такого друга)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> deleteFriend(@PathVariable @Parameter(name = "friendId", description = "ID пользователя, которого удаляют из друзей",
                                                  in = ParameterIn.PATH, example = "2") Long friendId) {
        Long initiatorId = userService.deleteFriend(friendId);
        return ResponseEntity.ok(new ActionResponse(initiatorId, String.format("Пользователь с id = %s удалил из друзей пользователя с id = %s", initiatorId, friendId)));
    }

    // Служебный список всех пользователей: доступен только администратору,
    // проверка роли выполняется аннотацией @PreAuthorize.
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех пользователей из базы данных (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все пользователи получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<UserResponse>> getAllUsers(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                         @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество пользователей на странице") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id"));
        return ResponseEntity.ok(userService.getAllUsers(pageable));
    }

    // Наружу отдаётся только id: клиенту он нужен для перехода к профилю,
    // а данные пользователя для этого не требуются.
    @GetMapping("/id-by-username")
    @Operation(summary = "Получение id пользователя по его имени")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Id получен", content = @Content(mediaType = "application/json", schema = @Schema(implementation = IdResponse.class),
                    examples = @ExampleObject("{\"id\": 1}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<IdResponse> getUserIdByUsername(@RequestParam @Parameter(name = "username", description = "Имя пользователя, по которому ищется id",
            in = ParameterIn.QUERY, example = "Sergey") String username) {
        return ResponseEntity.ok(new IdResponse(userService.getUserIdByUsername(username)));
    }

    // Друзья текущего пользователя: список постраничный, чтобы не грузить
    // всю дружбу сразу.
    @GetMapping("/me/friends")
    @Operation(summary = "Получение друзей текущего пользователя постранично")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Друзья получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<UserResponse>> getFriendsOfCurrentUser(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                                      @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество друзей на странице") int size) {
        return ResponseEntity.ok(userService.getFriendsOfCurrentUser(PageRequest.of(page, size)));
    }

    // Подписчики текущего пользователя: список постраничный, чтобы не грузить
    // всех подписчиков сразу.
    @GetMapping("/me/followers")
    @Operation(summary = "Получение подписчиков текущего пользователя постранично")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Подписчики получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<UserResponse>> getFollowersOfCurrentUser(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                                        @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество подписчиков на странице") int size) {
        return ResponseEntity.ok(userService.getFollowersOfCurrentUser(PageRequest.of(page, size)));
    }
}
