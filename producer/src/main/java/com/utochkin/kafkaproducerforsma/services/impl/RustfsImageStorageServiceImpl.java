package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.StorageException;
import com.utochkin.kafkaproducerforsma.props.RustfsProperties;
import com.utochkin.kafkaproducerforsma.services.interfaces.ImageStorageService;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * Реализация хранилища картинок на S3 (RustFS, клиент — MinIO Java SDK).
 * Выделена из PostServiceImpl, чтобы сервис постов занимался только
 * бизнес-логикой (принцип единственной ответственности).
 * <p>
 * Ошибки делятся на два класса: некорректный файл — BadInputDataException
 * (400, виноват клиент), сбои хранилища — StorageException (500, серверная
 * проблема).
 */
@Service
public class RustfsImageStorageServiceImpl implements ImageStorageService {

    private final MinioClient rustfsClient;
    // Клиент с внешним endpoint: подписывает presigned-ссылки адресом,
    // который открывает браузер пользователя с хоста.
    private final MinioClient presignRustfsClient;
    private final RustfsProperties rustfsProperties;
    // Бакет проверяется/создаётся один раз, а не при каждой загрузке:
    // флаг вместо @PostConstruct, чтобы недоступное при старте хранилище
    // не блокировало подъём всего приложения.
    private volatile boolean bucketReady = false;

    // Два клиента RustFS: обычный работает с внутренним endpoint (загрузка
    // и удаление), presign-клиент — с внешним (подпись ссылок для браузера).
    public RustfsImageStorageServiceImpl(@Qualifier("rustfsClient") MinioClient rustfsClient,
                                         @Qualifier("presignRustfsClient") MinioClient presignRustfsClient,
                                         RustfsProperties rustfsProperties) {
        this.rustfsClient = rustfsClient;
        this.presignRustfsClient = presignRustfsClient;
        this.rustfsProperties = rustfsProperties;
    }

    // Загрузка картинки в хранилище: валидация -> бакет -> putObject.
    // Возвращает имя объекта, под которым картинка живёт в RustFS (его
    // сохраняет пост — имя, не ссылку).
    @Override
    public String uploadImage(MultipartFile file) {
        // Валидация идёт первой: мусорный файл не должен порождать
        // сетевые вызовы к хранилищу.
        requireValidImage(file);
        createBucketOnce();
        String fileName = generateFileName(file);
        // Освобождение ресурса (try-with-resources): стрим закроется даже при
        // ошибке putObject.
        // Размер — из MultipartFile.getSize(): available() — лишь оценка
        // байтов без блокировки, а не размер файла.
        try (InputStream inputStream = file.getInputStream()) {
            saveImage(inputStream, file.getSize(), fileName);
        } catch (IOException e) {
            throw new StorageException("Не удалось прочитать файл картинки", e);
        }
        return fileName;
    }

    // Свежая presigned-ссылка на объект: подпись внешним адресом
    // хранилища, чтобы ссылка открывалась браузером с хоста.
    @Override
    public String getPresignedUrl(String fileName) {
        return getUrlImage(fileName);
    }

    // Удаление объекта из бакета — вызывается компенсациями PostServiceImpl
    // (откат загрузки, замена/удаление картинки после коммита).
    @Override
    public void deleteImage(String fileName) {
        removeImage(fileName);
    }

    // Допускаются только png/jpg/jpeg; Content-Type приходит от клиента
    // и не может служить единственной защитой, но отсекает явный мусор.
    // null и пустой файл — тоже некорректный ввод (400), а не NPE/500.
    private void requireValidImage(MultipartFile file) {
        String contentType = file.getContentType();
        if (contentType == null || !isSupportedContentType(contentType)) {
            throw new BadInputDataException("Некорректный файл картинки");
        }
        if (file.isEmpty()) {
            throw new BadInputDataException("Пустой файл картинки");
        }
    }

    // MIME image/jpg — нестандартный (стандарт — image/jpeg), но его шлют
    // многие клиенты: лояльно принимаем.
    private boolean isSupportedContentType(String contentType) {
        return contentType.equals("image/png")
                || contentType.equals("image/jpg")
                || contentType.equals("image/jpeg");
    }

    // Имя объекта — UUID: это исключает коллизии и перезапись чужих картинок.
    // Расширение берётся из уже проверенного Content-Type:
    // originalFilename контролируется клиентом (может быть null или нести
    // мусор) и на уникальность не влияет.
    private String generateFileName(MultipartFile file) {
        String extension = "image/png".equals(file.getContentType()) ? ".png" : ".jpg";
        return UUID.randomUUID() + extension;
    }

    // Первая загрузка проверяет/создаёт бакет, остальные идут без сетевого
    // roundtrip. Гонка двух первых потоков безопасна: повторное создание
    // существующего бакета обрабатывается в createBucket.
    private void createBucketOnce() {
        if (bucketReady) {
            return;
        }
        createBucket();
        bucketReady = true;
    }

    // Создаёт бакет, если его нет. Повторное создание уже существующего
    // бакета — успех, а не ошибка: гонку двух первых загрузок см. выше.
    private void createBucket() {
        try {
            if (!rustfsClient.bucketExists(BucketExistsArgs.builder()
                    .bucket(rustfsProperties.getBucket())
                    .build())) {
                rustfsClient.makeBucket(MakeBucketArgs.builder()
                        .bucket(rustfsProperties.getBucket())
                        .build());
            }
        } catch (ErrorResponseException e) {
            // Два потока одновременно создали один бакет: второму придёт
            // «уже существует» — это успех, а не ошибка.
            String code = e.errorResponse() != null ? e.errorResponse().code() : null;
            if (!"BucketAlreadyOwnedByYou".equals(code) && !"BucketAlreadyExists".equals(code)) {
                throw new StorageException("Не удалось создать бакет " + rustfsProperties.getBucket(), e);
            }
        } catch (Exception e) {
            throw new StorageException("Не удалось создать бакет " + rustfsProperties.getBucket(), e);
        }
    }

    // Потоковая загрузка (putObject): точный size из MultipartFile, partSize -1 —
    // SDK вычисляет размер части сам (для стрима это допустимо).
    private void saveImage(final InputStream inputStream, final long size, final String fileName) {
        try {
            rustfsClient.putObject(PutObjectArgs.builder()
                    .stream(inputStream, size, -1)
                    .bucket(rustfsProperties.getBucket())
                    .object(fileName)
                    .build());
        } catch (Exception e) {
            throw new StorageException("Не удалось загрузить картинку в хранилище", e);
        }
    }

    // Ссылка Presigned живёт ограниченное время — хранить её в БД бессрочно
    // нельзя, ссылка протухнет (известный долг проекта). Подписывается
    // внешним адресом хранилища, чтобы ссылка открывалась с хоста.
    // Подпись локальная (HMAC, без сетевого вызова), но ошибки ключей и
    // аргументов возможны — оборачиваем.
    private String getUrlImage(String fileName) {
        try {
            return presignRustfsClient.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .method(Method.GET)
                            .bucket(rustfsProperties.getBucket())
                            .object(fileName)
                            .build());
        } catch (Exception e) {
            throw new StorageException("Не удалось подписать ссылку на картинку", e);
        }
    }

    // Удаление объекта (removeObject) основным клиентом (внутренний endpoint).
    // S3-удаление отсутствующего объекта — успешный no-op, идемпотентность
    // бесплатна.
    private void removeImage(String fileName) {
        try {
            rustfsClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(rustfsProperties.getBucket())
                    .object(fileName)
                    .build());
        } catch (Exception e) {
            throw new StorageException("Не удалось удалить картинку из хранилища", e);
        }
    }
}
