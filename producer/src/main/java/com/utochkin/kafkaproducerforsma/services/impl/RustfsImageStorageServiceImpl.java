package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.props.RustfsProperties;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.http.Method;
import lombok.SneakyThrows;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Реализация хранилища картинок на S3 (RustFS, клиент — MinIO Java SDK).
 * Выделена из PostServiceImpl, чтобы сервис постов занимался только
 * бизнес-логикой (принцип единственной ответственности).
 */
@Service
public class RustfsImageStorageServiceImpl implements ImageStorageService {

    private final MinioClient rustfsClient;
    // Клиент с внешним endpoint: подписывает presigned-ссылки адресом,
    // который открывает браузер пользователя с хоста.
    private final MinioClient presignRustfsClient;
    private final RustfsProperties rustfsProperties;

    public RustfsImageStorageServiceImpl(@Qualifier("rustfsClient") MinioClient rustfsClient,
                                         @Qualifier("presignRustfsClient") MinioClient presignRustfsClient,
                                         RustfsProperties rustfsProperties) {
        this.rustfsClient = rustfsClient;
        this.presignRustfsClient = presignRustfsClient;
        this.rustfsProperties = rustfsProperties;
    }

    @Override
    public String uploadImage(MultipartFile file) {
        try {
            createBucket();
        } catch (Exception e) {
            throw new BadInputDataException("Не удалось загрузить картинку: " + e.getMessage());
        }
        if (!isValid(file)) {
            throw new BadInputDataException("Некорректный файл картинки");
        }
        String fileName = generateFileName(file);
        InputStream inputStream;
        try {
            inputStream = file.getInputStream();
            saveImage(inputStream, fileName);
            inputStream.close();
        } catch (Exception e) {
            throw new BadInputDataException("Не удалось загрузить картинку: " + e.getMessage());
        }
        return fileName;
    }

    @Override
    public String getPresignedUrl(String fileName) {
        return getUrlImage(fileName);
    }

    @Override
    public void deleteImage(String fileName) {
        removeImage(fileName);
    }

    // Допускаются только png/jpg/jpeg: Content-Type приходит от клиента
    // и не может служить единственной защитой, но отсекает явный мусор.
    private boolean isValid(MultipartFile multipartFile) {
        boolean result = true;
        String contentType = multipartFile.getContentType();
        Objects.requireNonNull(contentType, "Content-Type не должен быть null.");
        if (!isSupportedContentType(contentType)) {
            result = false;
        }
        return result;
    }

    private boolean isSupportedContentType(String contentType) {
        return contentType.equals("image/png")
                || contentType.equals("image/jpg")
                || contentType.equals("image/jpeg");
    }

    @SneakyThrows
    private void createBucket() {
        boolean found = rustfsClient.bucketExists(BucketExistsArgs.builder()
                .bucket(rustfsProperties.getBucket())
                .build());
        if (!found) {
            rustfsClient.makeBucket(MakeBucketArgs.builder()
                    .bucket(rustfsProperties.getBucket())
                    .build());
        }
    }

    // UUID в имени исключает коллизии и перезапись чужих картинок.
    private String generateFileName(final MultipartFile file) {
        String name = file.getOriginalFilename();
        return UUID.randomUUID() + ": <" + LocalDateTime.now() + "> " + name;
    }

    @SneakyThrows
    private void saveImage(final InputStream inputStream,
                           final String fileName) {
        rustfsClient.putObject(PutObjectArgs.builder()
                .stream(inputStream, inputStream.available(), -1)
                .bucket(rustfsProperties.getBucket())
                .object(fileName)
                .build());
    }

    // Presigned-ссылка живёт ограниченное время — хранить её в БД бессрочно
    // нельзя, ссылка протухнет (известный долг проекта). Подписывается
    // внешним адресом хранилища, чтобы ссылка открывалась с хоста.
    @SneakyThrows
    private String getUrlImage(String fileName) {
        return presignRustfsClient.getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .method(Method.GET)
                        .bucket(rustfsProperties.getBucket())
                        .object(fileName)
                        .build());
    }

    @SneakyThrows
    private void removeImage(String fileName) {
        rustfsClient.removeObject(RemoveObjectArgs.builder()
                .bucket(rustfsProperties.getBucket())
                .object(fileName)
                .build());
    }
}
