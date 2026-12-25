package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Ответ на действие: {"id": 1, "message": "Пользователь с id = 1 отправил заявку в друзья пользователю с id = 2"}.
 * <p>
 * Зачем оба поля: API отдаёт JSON единообразно (не «то ли JSON, то ли
 * строка»), но текст результата клиенту и человеку нужен — по одному id
 * непонятно, что именно произошло (у кого id, кому заявка, что удалено).
 * Поэтому id остаётся машинным полем, а message — читаемым объяснением
 * в том же виде, в каком раньше шёл текстом тела ответа.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Результат действия: идентификатор и текст результата")
public class ActionResponse implements Serializable {

    // Идентификатор, к которому относится действие: id актора, созданного
    // чата, удалённого поста — в зависимости от эндпоинта.
    @Schema(description = "Id, к которому относится действие", example = "1", type = "integer", format = "int64")
    private Long id;

    // Читаемый результат действия: что именно произошло.
    @Schema(description = "Текст результата действия", example = "Пользователь с id = 1 отправил заявку в друзья пользователю с id = 2",
            type = "string")
    private String message;
}
