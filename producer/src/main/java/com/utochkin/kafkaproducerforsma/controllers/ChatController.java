package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ActionResponse;
import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.dto.response.LastMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 * REST-контроллер чатов: создание, вступление/выход, история сообщений.
 * Список всех чатов доступен только администратору (@PreAuthorize).
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/v1/chats")
@Tag(name = "Эндпоинты чатов", description = "API чатов")
public class ChatController {
    private final ChatService chatService;

    // Чат отдаётся только его участникам: проверка участия выполняется
    // в сервисе, постороннему придёт 403.
    @GetMapping("/{chatId}")
    @Operation(summary = "Получение чата по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Чат получен", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ChatResponse.class))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ChatResponse> getChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        return ResponseEntity.ok(chatService.getChatById(chatId));
    }

    // Последнее сообщение берётся из денормализованного поля чата,
    // поэтому отдельный запрос к истории сообщений не нужен.
    @GetMapping("/{chatId}/last-message")
    @Operation(summary = "Получение последнего сообщения в чате по id чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Последнее сообщение получено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = LastMessageResponse.class),
                    examples = @ExampleObject("{\"text\": \"Привет!\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<LastMessageResponse> getLastMessageFromChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        String lastMessage = chatService.getLastMessage(chatId);
        // Пустой чат не должен отдавать «Последнее сообщение в чате: null»:
        // в ответе просто text = null.
        return ResponseEntity.ok(new LastMessageResponse(lastMessage));
    }

    // Между парой пользователей чат создаётся один раз: повторный запрос
    // не создаст второй чат, а вернёт существующий.
    // Аннотация Swagger @RequestBody (описание тела запроса в Swagger UI)
    // указывается полным именем: одноимённую аннотацию Spring уже импортировал,
    // и обе с одним коротким именем в одном файле не уживаются.
    @PostMapping
    @Operation(summary = "Создание чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Чат создан", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Чат с id = 1 создан между пользователями с id = 1 и 2\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> createChat(@RequestBody @Valid @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = CreateChatRequest.class),
            encoding = @Encoding(name = "createChatRequest", contentType = "application/json")), description = "Ввод id первого и второго пользователей для создания чата между ними", required = true) CreateChatRequest request) {
        ChatResponse chatCreated = chatService.createChat(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(new ActionResponse(chatCreated.getId(),
                String.format("Чат с id = %s создан между пользователями с id = %s и %s", chatCreated.getId(), request.getFirstUserId(), request.getSecondUserId())));
    }

    // Удалить чат может любой его участник, в том числе вышедший:
    // вместе с чатом удаляется и история сообщений.
    @DeleteMapping("/{chatId}")
    @Operation(summary = "Удаление чата по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Чат удалён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Чат с id = 1 удалён!\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> deleteChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        chatService.deleteChatById(chatId);
        return ResponseEntity.ok(new ActionResponse(chatId, String.format("Чат с id = %d удалён!", chatId)));
    }

    // Вернуться в чат может только тот, кто его покинул: посторонний
    // в чат не вступает.
    @PostMapping("/{chatId}/members")
    @Operation(summary = "Возврат текущего пользователя в чат, из которого он вышел")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Пользователь вернулся в чат", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пользователь с id = 1 вернулся в чат с id = 1\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> joinChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        Long userId = chatService.joinChat(chatId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new ActionResponse(userId,
                String.format("Пользователь с id = %s вернулся в чат с id = %s", userId, chatId)));
    }

    // Выход не удаляет чат: у него есть второй участник, а вышедший
    // может вернуться с прежней историей.
    @DeleteMapping("/{chatId}/members")
    @Operation(summary = "Выход текущего пользователя из чата")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пользователь покинул чат", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пользователь с id = 1 покинул чат с id = 1\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> leaveChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId) {
        Long userId = chatService.leaveChat(chatId);
        return ResponseEntity.ok(new ActionResponse(userId,
                String.format("Пользователь с id = %s покинул чат с id = %s", userId, chatId)));
    }

    // Список включает и чаты, из которых пользователь вышел:
    // так можно найти id чата и вернуться в него.
    @GetMapping("/my")
    @Operation(summary = "Список чатов текущего пользователя (включая чаты, из которых он вышел)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Чаты получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = MyChatResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация")
    })
    public ResponseEntity<List<MyChatResponse>> getMyChats(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                           @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество чатов на странице") int size) {
        // Сортировка по id по убыванию: свежие чаты первыми.
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return ResponseEntity.ok(chatService.getMyChats(pageable));
    }

    // Служебный список всех чатов: доступен только администратору,
    // проверка роли выполняется аннотацией @PreAuthorize.
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех существующих чатов между пользователями (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все чаты получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = ChatResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<ChatResponse>> getAllChats(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                          @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество чатов на странице") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id"));
        return ResponseEntity.ok(chatService.getAllChats(pageable));
    }

    // История отдаётся постранично: большие чаты не загружаются целиком.
    @GetMapping("/{chatId}/messages")
    @Operation(summary = "Получение истории сообщений в чате между пользователями постранично")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "История сообщений получена", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = MessageResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<MessageResponse>> getAllMessagesInChat(@PathVariable @Parameter(name = "chatId", description = "ID чата", in = ParameterIn.PATH, example = "1") Long chatId,
                                                                       @Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                                       @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество сообщений на странице") int size) {
        return ResponseEntity.ok(chatService.getAllMessagesInChat(chatId, PageRequest.of(page, size)));
    }

}
