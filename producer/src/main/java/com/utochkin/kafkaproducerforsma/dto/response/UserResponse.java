package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Ответ с данными пользователя: id, имя и email. Пароля здесь нет вообще —
 * наружу он не отдаётся ни при каких условиях.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Пользователь")
public class UserResponse implements Serializable {

    // Идентификатор пользователя; назначается БД.
    @Schema(description = "Id пользователя", example = "1", type = "integer", format = "int64")
    private Long id;

    // Имя пользователя (логин).
    @Schema(description = "Имя пользователя", example = "Sergey", type = "string")
    private String name;

    // Электронная почта пользователя.
    @Schema(description = "Электронная почта пользователя", example = "Sergey@gmail.com", type = "string")
    private String email;
}
