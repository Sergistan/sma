package com.utochkin.kafkaproducerforsma.services.interfaces;

import org.springframework.web.multipart.MultipartFile;

/**
 * Абстракция файлового хранилища картинок постов.
 * Бизнес-логика постов работает только с этим интерфейсом и не знает,
 * где физически лежат файлы (RustFS, локальный диск, S3 и т.д.).
 */
public interface ImageStorageService {

    // Проверяет файл и сохраняет его в хранилище; возвращает уникальное имя.
    String uploadImage(MultipartFile file);

    // Возвращает временную (presigned) ссылку для чтения файла.
    String getPresignedUrl(String fileName);

    // Удаляет файл из хранилища.
    void deleteImage(String fileName);
}
