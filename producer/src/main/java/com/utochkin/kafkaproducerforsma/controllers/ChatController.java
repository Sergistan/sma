package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 * REST-контроллер чатов: создание, вступление/выход, история сообщений.
 * Список всех чатов доступен только администратору (@PreAuthorize).
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/v1/chats")
@Tag(name = "Chat endpoints", description = "Chat API")
public class ChatController {
    private final ChatService chatService;

    @GetMapping("/{chatId}")
    @Operation(summary = "Получение чата по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Чат получен", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ChatDto.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        return new ResponseEntity<>(chatService.getChatById(chatId), HttpStatus.OK);
    }

    @GetMapping("/{chatId}/last-message")
    @Operation(summary = "Получение последнего сообщения в чате по id чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Последнее сообщение получено", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Последнее сообщение в чате: ***"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getLastMessageFromChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        String lastMessage = chatService.getLastMessage(chatId);
        return new ResponseEntity<>(String.format("Последнее сообщение в чате: %s", lastMessage), HttpStatus.OK);
    }

    @PostMapping
    @Operation(summary = "Создание чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Чат создан", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Чат с id = 1 создан между пользователями с id = 1 и 2"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> createChat(@RequestBody @Valid @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ChatDto.class),
            encoding = @Encoding(name = "chatDto", contentType = "application/json")), description = "Ввод id первого и второго пользователей для создания чата между ними", required = true) ChatDto chatDto) {
        ChatDto chatCreated = chatService.createChat(chatDto);
        return new ResponseEntity<>(String.format("Чат с id = %s создан между пользователями с id = %s и %s", chatCreated.getId(), chatDto.getFirstUserId(), chatDto.getSecondUserId()), HttpStatus.CREATED);
    }

    @DeleteMapping("/{chatId}")
    @Operation(summary = "Удаление чата по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Чат удалён", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Чат с id = 1 удалён!"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> deleteChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        chatService.deleteChatById(chatId);
        return new ResponseEntity<>(String.format("Чат с id = %d удалён!", chatId), HttpStatus.OK);
    }

    @PostMapping("/{chatId}/members")
    @Operation(summary = "Присоединение текущего пользователя к чату")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пользователь присоединился к чату", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 1 присоединился к чату с id = 1"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> joinChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        Long userId = chatService.joinChat(chatId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s присоединился к чату с id = %s", userId, chatId), HttpStatus.OK);
    }

    @DeleteMapping("/{chatId}/members")
    @Operation(summary = "Выход текущего пользователя из чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пользователь покинул чат", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пользователь с id = 1 покинул чат с id = 1"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> leaveChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        Long userId = chatService.leaveChat(chatId);
        return new ResponseEntity<>(String.format("Пользователь с id = %s покинул чат с id = %s", userId, chatId), HttpStatus.OK);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех существующих чатов между пользователями (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все чаты получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = ChatDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getAllChats(@NotNull @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                         @NotNull @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество чатов на странице") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").ascending());
        return new ResponseEntity<>(chatService.getAllChats(pageable), HttpStatus.OK);
    }

    @GetMapping("/{chatId}/messages")
    @Operation(summary = "Получение истории сообщений в чате между пользователями")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "История сообщений получена", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = MessageDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getAllMessagesInChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        return new ResponseEntity<>(chatService.getAllMessagesInChat(chatId), HttpStatus.OK);
    }

}
