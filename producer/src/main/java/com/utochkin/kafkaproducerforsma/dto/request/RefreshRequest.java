package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело запроса на обновление токенов: refresh-токен в виде объекта
 * {"refreshToken": "..."}.
 * <p>
 * Раньше токен принимался «голой» строкой в теле запроса — формат без
 * названия поля трудно описать в Swagger и легко перепутать при копировании.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на обновление access- и refresh-токенов")
public class RefreshRequest implements Serializable {

    // Refresh-токен, выданный при логине или предыдущем обновлении.
    @NotBlank(message = "Refresh-токен не должен быть пустым.")
    @Schema(description = "Текущий refresh-токен", example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJTZXJneWV5In0.подпись",
            type = "string")
    private String refreshToken;
}
