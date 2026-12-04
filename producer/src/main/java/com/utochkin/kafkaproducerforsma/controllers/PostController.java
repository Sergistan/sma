package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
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
import jakarta.validation.constraints.NotNull;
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

/**
 * REST-контроллер постов: CRUD, лента (multipart: postDto + файл).
 * Список всех постов доступен только администратору (@PreAuthorize).
 */
@RestController
@RequestMapping("/api/v1/posts")
@RequiredArgsConstructor
@Tag(name = "Post endpoints", description = "Post API")
public class PostController {

    private final PostService postService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Создание поста")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Пост создан", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostDto.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    @RequestBody(content = @Content(encoding = @Encoding(name = "postDto", contentType = "application/json")), description = "Ввод описания, сообщения и загрузка картинки для создания поста")
    public ResponseEntity<?> createPost(@Valid @RequestPart(value = "postDto") PostDto postDto, @RequestPart(value = "file", required = false) MultipartFile file) {
        PostDto savedPost = postService.createPost(postDto, file);
        return new ResponseEntity<>(savedPost, HttpStatus.CREATED);
    }

    @GetMapping("/{postId}")
    @Operation(summary = "Получение поста по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост получен", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostDto.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getPost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId) {
        return new ResponseEntity<>(postService.getPost(postId), HttpStatus.OK);
    }

    @PutMapping(value = "/{postId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Изменение данных в посте")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост изменён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PostDto.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    @RequestBody(content = @Content(encoding = @Encoding(name = "postDto", contentType = "application/json")), description = "Ввод описания, сообщения и загрузка картинки для изменения существующего поста")
    public ResponseEntity<?> updatePost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId,
                                        @Valid @RequestPart(value = "postDto") PostDto postDto,
                                        @RequestPart(value = "file", required = false) MultipartFile file) {
        PostDto updatedPost = postService.updatePost(postId, postDto, file);
        return new ResponseEntity<>(updatedPost, HttpStatus.OK);
    }

    @DeleteMapping("/{postId}")
    @Operation(summary = "Удаление поста по id")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Пост удалён", content = @Content(schema = @Schema(implementation = String.class),
                    examples = @ExampleObject("Пост с id = 1 удалён!"))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> deletePost(@PathVariable @Parameter(name = "postId", description = "ID поста", in = ParameterIn.PATH, example = "1") Long postId) {
        Long idDeletedPost = postService.deletePost(postId);
        return new ResponseEntity<>(String.format("Пост с id = %d удалён!", idDeletedPost), HttpStatus.OK);
    }

    @GetMapping("/feed")
    @Operation(summary = "Получение ленты активности: собственные посты + посты пользователей, на которых подписан текущий пользователь")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Лента получена", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = PostDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getFeed(@NotNull @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы ленты активности (начинается с 0)",
                                                 in = ParameterIn.QUERY, example = "0") int page,
                                     @NotNull @RequestParam(defaultValue = "2") @Parameter(name = "size", description = "Размер отображаемой страницы ленты активности",
                                                 in = ParameterIn.QUERY, example = "2") int size,
                                     @NotNull @RequestParam(defaultValue = "true") @Parameter(name = "isSortAsDesc", description = "Сортировка по времени создания постов (true - по убыванию, false - по возрастанию)",
                                                 in = ParameterIn.QUERY, example = "true") boolean isSortAsDesc) {
        Sort sortByCreatedAt = isSortAsDesc ? Sort.by("created_at").descending() : Sort.by("created_at");
        Pageable pageable = PageRequest.of(page, size, sortByCreatedAt);
        return new ResponseEntity<>(postService.getFeed(pageable), HttpStatus.OK);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Получение всех постов из базы данных (доступно только пользователям с ролью ADMIN)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Все посты получены", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = PostDto.class)))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<?> getAllPosts(@NotNull @RequestParam(defaultValue = "0") @Parameter(name = "page", description = "Номер отображаемой страницы (начиная с 0)") int page,
                                         @NotNull @RequestParam(defaultValue = "10") @Parameter(name = "size", description = "Количество постов на странице") int size) {
        // Сортировка — по СВОЙСТВУ сущности (createdAt), не по имени колонки:
        // findAll(Pageable) не нативный и резолвит имена свойств.
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return new ResponseEntity<>(postService.getAllPosts(pageable), HttpStatus.OK);
    }
}
