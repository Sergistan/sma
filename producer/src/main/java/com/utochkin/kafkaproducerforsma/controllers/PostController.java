package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ActionResponse;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.PostService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * REST-контроллер постов: CRUD, лента (multipart: postDto + файл).
 * Список всех постов доступен только администратору (@PreAuthorize).
 */
@RestController
@RequestMapping("/api/v1/posts")
@RequiredArgsConstructor
@Tag(name = "Эндпоинты постов", description = "API постов")
public class PostController {

    private final PostService postService;

    // Автор поста — владелец токена, а не отправитель запроса; приложенная
    // картинка уходит в объектное хранилище, в посте хранится только её имя.
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Создание поста")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Пост создан", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostResponse.class))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "413", description = "Файл картинки больше 10MB", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    @RequestBody(content = @Content(encoding = @Encoding(name = "postDto", contentType = "application/json")), description = "Ввод описания, сообщения и загрузка картинки для создания поста")
    public ResponseEntity<PostResponse> createPost(@Valid @RequestPart(value = "postDto") PostRequest postRequest, @RequestPart(value = "file", required = false) MultipartFile file) {
        PostResponse savedPost = postService.createPost(postRequest, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(savedPost);
    }

    // Пост читается чаще, чем меняется, поэтому результат кэшируется
    // в сервисе, а ссылка на картинку выдаётся свежей.
    @GetMapping("/{postId}")
    @Operation(summary = "Получение поста по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост получен", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostResponse.class))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PostResponse> getPost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId) {
        return ResponseEntity.ok(postService.getPost(postId));
    }

    // Правка разрешена только автору; старая картинка удаляется из хранилища
    // лишь при замене на новую, иначе правка текста стёрла бы изображение.
    @PutMapping(value = "/{postId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Изменение данных в посте")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост изменён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostResponse.class))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "413", description = "Файл картинки больше 10MB", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    @RequestBody(content = @Content(encoding = @Encoding(name = "postDto", contentType = "application/json")), description = "Ввод описания, сообщения и загрузка картинки для изменения существующего поста")
    public ResponseEntity<PostResponse> updatePost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId,
                                                   @Valid @RequestPart(value = "postDto") PostRequest postRequest,
                                                   @RequestPart(value = "file", required = false) MultipartFile file) {
        PostResponse updatedPost = postService.updatePost(postId, postRequest, file);
        return ResponseEntity.ok(updatedPost);
    }

    // Пост удаляется вместе с картинкой: иначе в хранилище копились бы
    // объекты, на которые никто не ссылается.
    @DeleteMapping("/{postId}")
    @Operation(summary = "Удаление поста по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост удалён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ActionResponse.class),
                    examples = @ExampleObject("{\"id\": 1, \"message\": \"Пост с id = 1 удалён!\"}"))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ActionResponse> deletePost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId) {
        Long idDeletedPost = postService.deletePost(postId);
        return ResponseEntity.ok(new ActionResponse(idDeletedPost, String.format("Пост с id = %d удалён!", idDeletedPost)));
    }

    // Лента отдаётся постранично и сортируется по created_at: направление
    // сортировки выбирает клиент, а посты достаются пачками.
    @GetMapping("/feed")
    @Operation(summary = "Получение ленты активности: собственные посты + посты пользователей, на которых подписан текущий пользователь")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Лента получена", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = PostResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<PostResponse>> getFeed(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы ленты активности (начинается с 0)",
                                                 in = ParameterIn.QUERY, example = "0") int page,
                                                 @Min(1) @Max(100) @RequestParam(defaultValue = "2") @Parameter(name = "size", description = "Размер отображаемой страницы ленты активности",
                                                 in = ParameterIn.QUERY, example = "2") int size,
                                                 @RequestParam(defaultValue = "true") @Parameter(name = "isSortAsDesc", description = "Сортировка по времени создания постов (true - по убыванию, false - по возрастанию)",
                                                 in = ParameterIn.QUERY, example = "true") boolean isSortAsDesc) {
        // Сортировка — по СВОЙСТВУ сущности (createdAt), не по имени колонки
        // из БД: запрос ленты на JPQL, и имя свойства одно и то же здесь,
        // в запросе и в тестах.
        Sort sortByCreatedAt = isSortAsDesc ? Sort.by("createdAt").descending() : Sort.by("createdAt");
        Pageable pageable = PageRequest.of(page, size, sortByCreatedAt);
        return ResponseEntity.ok(postService.getFeed(pageable));
    }

    // Служебный список всех постов: доступен только администратору,
    // проверка роли выполняется аннотацией @PreAuthorize.
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех постов из базы данных (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все посты получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = PostResponse.class)))),
            @ApiResponse(responseCode = "401", description = "Требуется аутентификация"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<PostResponse>> getAllPosts(@Min(0) @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                                         @Min(1) @Max(100) @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество постов на странице") int size) {
        // Сортировка — по СВОЙСТВУ сущности (createdAt), не по имени колонки из БД:
        // findAll(Pageable) не нативный и резолвит имена свойств.
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return ResponseEntity.ok(postService.getAllPosts(pageable));
    }
}
