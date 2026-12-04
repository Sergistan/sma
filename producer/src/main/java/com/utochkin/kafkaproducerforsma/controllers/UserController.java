package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.UserDto;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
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
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST-контроллер пользователей: дружба, подписки, списки.
 * Список всех пользователей доступен только администратору (@PreAuthorize).
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "User endpoints", description = "User API")
public class UserController {

    private final UserService userService;

    @PostMapping("/{recipientId}/friend-requests")
    @Operation(summary = "Отправка заявки «добавить в друзья» получателю")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Заявка отправлена", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 1 отправил заявку в друзья пользователю с id = 2"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> sendFriendRequest(@PathVariable @Parameter(name = "recipientId", description = "ID пользователя, которому отправляется заявка «добавить в друзья»",
                                                         in = ParameterIn.PATH, example = "2") Long recipientId) {
        Long requesterId = userService.sendFriendRequest(recipientId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s отправил заявку в друзья пользователю с id = %s", requesterId, recipientId), HttpStatus.OK);
    }

    @PutMapping("/{requesterId}/friend-requests")
    @Operation(summary = "Принятие заявки «добавить в друзья»")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Заявка принята", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 2 принял заявку в друзья от пользователя с id = 1"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> acceptFriendRequest(@PathVariable @Parameter(name = "requesterId", description = "ID пользователя, отправившего заявку «добавить в друзья»",
            in = ParameterIn.PATH, example = "1") Long requesterId) {
        Long accepterId = userService.acceptFriendRequest(requesterId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s принял заявку в друзья от пользователя с id = %s", accepterId, requesterId), HttpStatus.OK);
    }

    @DeleteMapping("/{requesterId}/friend-requests")
    @Operation(summary = "Отклонение заявки «добавить в друзья»")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Заявка отклонена", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 2 отклонил заявку в друзья от пользователя с id = 1"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> rejectFriendRequest(@PathVariable @Parameter(name = "requesterId", description = "ID пользователя, отправившего заявку «добавить в друзья»",
            in = ParameterIn.PATH, example = "1") Long requesterId) {
        Long rejecterId = userService.rejectFriendRequest(requesterId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s отклонил заявку в друзья от пользователя с id = %s", rejecterId, requesterId), HttpStatus.OK);
    }

    @DeleteMapping("/me/following/{userId}")
    @Operation(summary = "Отписка текущего пользователя от указанного")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Отписка выполнена", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 1 отписался от пользователя с id = 2"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> unfollowUser(@PathVariable @Parameter(name = "userId", description = "ID пользователя, от которого отписывается текущий пользователь",
                                                    in = ParameterIn.PATH, example = "2") Long userId) {
        Long unfollowerId = userService.unfollowUser(userId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s отписался от пользователя с id = %s", unfollowerId, userId), HttpStatus.OK);
    }

    @DeleteMapping("/{friendId}/friends")
    @Operation(summary = "Удаление пользователя из друзей")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Друг удалён", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 1 удалил из друзей пользователя с id = 2"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> deleteFriend(@PathVariable @Parameter(name = "friendId", description = "ID пользователя, которого удаляют из друзей",
                                                  in = ParameterIn.PATH, example = "2") Long friendId) {
        Long initiatorId = userService.deleteFriend(friendId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s удалил из друзей пользователя с id = %s", initiatorId, friendId), HttpStatus.OK);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех пользователей из базы данных (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все пользователи получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getAllUsers(@NotNull @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                         @NotNull @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество пользователей на странице") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").ascending());
        return new ResponseEntity<>(userService.getAllUsers(pageable), HttpStatus.OK);
    }

    @GetMapping("/id-by-username")
    @Operation(summary = "Получение id пользователя по его имени")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Id получен", content = @Content(schema = @Schema(implementation = Long.class), examples = @ExampleObject("1"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Long> getUserIdByUsername(@NotNull @RequestParam @Parameter(name = "username", description = "Имя пользователя, по которому ищется id",
            in = ParameterIn.QUERY, example = "Sergey") String username) {
        return new ResponseEntity<>(userService.getUserIdByUsername(username), HttpStatus.OK);
    }

    @GetMapping("/me/friends")
    @Operation(summary = "Получение всех друзей текущего пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Друзья получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getFriendsOfCurrentUser() {
        return new ResponseEntity<>(userService.getFriendsOfCurrentUser(), HttpStatus.OK);
    }

    @GetMapping("/me/followers")
    @Operation(summary = "Получение всех подписчиков текущего пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Подписчики получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = UserDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getFollowersOfCurrentUser() {
        return new ResponseEntity<>(userService.getFollowersOfCurrentUser(), HttpStatus.OK);
    }
}
