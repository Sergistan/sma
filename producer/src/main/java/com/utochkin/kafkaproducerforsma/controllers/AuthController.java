package com.utochkin.kafkaproducerforsma.controllers;


import com.utochkin.kafkaproducerforsma.dto.request.LoginRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RefreshRequest;
import com.utochkin.kafkaproducerforsma.dto.request.RegisterRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ErrorResponse;
import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.services.interfaces.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST-контроллер аутентификации: логин, регистрация, refresh токенов.
 * Все эндпоинты публичные (permitAll в AppConfig).
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Эндпоинты аутентификации", description = "API аутентификации")
public class AuthController {

    private final AuthService authService;

    // Проверку учётных данных делает сервис аутентификации: контроллер лишь
    // отдаёт клиенту выданную пару access/refresh токенов.
    // Аннотация Swagger @RequestBody (описание тела запроса в Swagger UI)
    // указывается полным именем: одноимённую аннотацию Spring уже импортировал,
    // и обе с одним коротким именем в одном файле не уживаются.
    @PostMapping("/login")
    @Operation(summary = "Аутентификация пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешная аутентификация", content = @Content(mediaType = "application/json", schema = @Schema(implementation = TokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<TokenResponse> login(@RequestBody @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = LoginRequest.class),
            encoding = @Encoding(name = "loginRequest", contentType = "application/json")), description = "Ввод имени и пароля пользователя для прохождения аутентификации", required = true) @Valid LoginRequest loginRequest) {
        TokenResponse login = authService.login(loginRequest);
        return ResponseEntity.ok(login);
    }

    // Пароль хешируется в сервисе, а наружу уходит DTO без пароля:
    // учётные данные клиенту возвращаться не должны.
    @PostMapping("/register")
    @Operation(summary = "Регистрация пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Пользователь зарегистрирован", content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<UserResponse> register(@RequestBody @Valid @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = RegisterRequest.class),
            encoding = @Encoding(name = "registerRequest", contentType = "application/json")), description = "Ввод имени, пароля и электронной почты для регистрации пользователя (Имя должно быть уникальным)",
            required = true) RegisterRequest registerRequest) {
        UserResponse userCreated = authService.register(registerRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(userCreated);
    }

    // Обмен refresh-токена на новую пару: клиент продлевает сессию после
    // истечения access-токена, не вводя пароль заново.
    // Тело запроса — объект с полем refreshToken (RefreshRequest), а не
    // «голая» строка: формат без названия поля трудно описать в Swagger.
    @PostMapping("/refresh")
    @Operation(summary = "Обновление токена аутентификации и токена обновления")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешное обновление токена", content = @Content(mediaType = "application/json", schema = @Schema(implementation = TokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "Некорректный запрос (пустой refresh-токен)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Не найдено", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Доступ запрещён", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<TokenResponse> refresh(@RequestBody @Valid @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = RefreshRequest.class),
            examples = @ExampleObject("{\"refreshToken\": \"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJTZXJneWV5IiwidHlwIjoicmVmcmVzaCJ9.подпись\"}"), encoding = @Encoding(name = "refreshRequest", contentType = "application/json")),
            description = "Текущий refresh-токен, выданный при логине или предыдущем обновлении", required = true) RefreshRequest refreshRequest) {
        TokenResponse refresh = authService.refresh(refreshRequest.getRefreshToken());
        return ResponseEntity.ok(refresh);
    }
}
