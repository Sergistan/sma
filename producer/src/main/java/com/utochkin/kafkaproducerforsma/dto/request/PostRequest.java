package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело запроса создания/изменения поста (часть postDto в multipart-запросе):
 * описание и текст. Картинка приходит отдельной частью file, автора сервер
 * берёт из токена — клиент не может задать ни id, ни автора, ни дату.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на создание/изменение поста")
public class PostRequest implements Serializable {

    // Короткое описание поста: не пустое, до 255 символов (posts.description varchar(255)).
    @Schema(description = "Описание поста", example = "Описание", type = "string", maxLength = 255)
    @NotBlank(message = "Описание не должно быть пустым.")
    @Size(max = 255, message = "Длина описания не должна превышать 255 символов.")
    private String description;

    // Текст поста: не пустой, до 255 символов (posts.message varchar(255)).
    @Schema(description = "Сообщение поста", example = "Сообщение", type = "string", maxLength = 255)
    @NotBlank(message = "Сообщение не должно быть пустым.")
    @Size(max = 255, message = "Длина сообщения не должна превышать 255 символов.")
    private String message;
}
