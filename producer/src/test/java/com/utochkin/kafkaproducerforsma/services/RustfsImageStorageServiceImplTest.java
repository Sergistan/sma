package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.StorageException;
import com.utochkin.kafkaproducerforsma.props.RustfsProperties;
import com.utochkin.kafkaproducerforsma.services.impl.RustfsImageStorageServiceImpl;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.ErrorResponse;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Юнит-тесты S3-хранилища: MinioClient подменён моком — сетевых вызовов
 * нет. Проверяются порядок валидации (мусорный файл не дёргает хранилище),
 * размер объекта из MultipartFile.getSize(), одноразовое создание бакета
 * и классы ошибок: 400 (BadInputDataException) для некорректного файла,
 * 500 (StorageException) для сбоев инфраструктуры.
 */
@ExtendWith(MockitoExtension.class)
class RustfsImageStorageServiceImplTest {

    @Mock
    private MinioClient rustfsClient;
    @Mock
    private MinioClient presignRustfsClient;

    private RustfsImageStorageServiceImpl imageStorageService;

    // Готовим сервис на моках MinioClient: бакет test-bucket, сетевых вызовов нет.
    @BeforeEach
    void setUp() {
        RustfsProperties properties = new RustfsProperties();
        properties.setBucket("test-bucket");
        imageStorageService = new RustfsImageStorageServiceImpl(rustfsClient, presignRustfsClient, properties);
    }

    // Корректный PNG-файл фиксированного размера: важен Content-Type,
    // а не содержимое.
    private MockMultipartFile pngFile() {
        return new MockMultipartFile("file", "picture.png", "image/png",
                "png-bytes".getBytes(StandardCharsets.UTF_8));
    }

    // Загрузка: объект кладётся с размером из getSize() (не available()) и
    // UUID-именем с расширением по Content-Type; бакет создаётся.
    @Test
    void uploadImagePutsObjectWithFileSizeAndUuidName() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        String fileName = imageStorageService.uploadImage(pngFile());

        ArgumentCaptor<PutObjectArgs> captor = ArgumentCaptor.forClass(PutObjectArgs.class);
        verify(rustfsClient).putObject(captor.capture());
        Assertions.assertEquals("test-bucket", captor.getValue().bucket());
        Assertions.assertEquals("png-bytes".getBytes(StandardCharsets.UTF_8).length,
                captor.getValue().objectSize());
        Assertions.assertTrue(captor.getValue().object().endsWith(".png"));
        Assertions.assertEquals(fileName, captor.getValue().object());
        verify(rustfsClient).makeBucket(any(MakeBucketArgs.class));
    }

    // Бакет проверяется один раз: вторая загрузка обходится без сетевого roundtrip.
    @Test
    void uploadImageChecksBucketOnlyOnce() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        imageStorageService.uploadImage(pngFile());
        imageStorageService.uploadImage(new MockMultipartFile("file", "p.jpg", "image/jpeg", new byte[]{1}));

        verify(rustfsClient, times(1)).bucketExists(any(BucketExistsArgs.class));
        verify(rustfsClient, never()).makeBucket(any(MakeBucketArgs.class));
        verify(rustfsClient, times(2)).putObject(any(PutObjectArgs.class));
    }

    // Гонка двух потоков на создание бакета: ответ «уже существует» —
    // успех, а не ошибка.
    @Test
    void uploadImageTreatsBucketAlreadyExistsAsSuccess() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        doThrow(new ErrorResponseException(
                new ErrorResponse("BucketAlreadyOwnedByYou", "Бакет уже существует", "test-bucket", null, null, null, null),
                null, null))
                .when(rustfsClient).makeBucket(any(MakeBucketArgs.class));
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        Assertions.assertNotNull(imageStorageService.uploadImage(pngFile()));
        verify(rustfsClient).putObject(any(PutObjectArgs.class));
    }

    // Гонка двух потоков: ответ «бакет уже существует» (BucketAlreadyExists) —
    // тоже успех, а не ошибка: второй поток создал бакет первым.
    @Test
    void uploadImageTreatsBucketAlreadyExistsCodeAsSuccess() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        doThrow(new ErrorResponseException(
                new ErrorResponse("BucketAlreadyExists", "Бакет уже существует", "test-bucket", null, null, null, null),
                null, null))
                .when(rustfsClient).makeBucket(any(MakeBucketArgs.class));
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        Assertions.assertNotNull(imageStorageService.uploadImage(pngFile()));
        verify(rustfsClient).putObject(any(PutObjectArgs.class));
    }

    // Нестандартный MIME image/jpg (вместо image/jpeg) клиенты шлют часто —
    // такой файл принимаем, расширение объекта — .jpg.
    @Test
    void uploadImageAcceptsNonStandardJpgContentType() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "picture.jpg", "image/jpg",
                "jpg-bytes".getBytes(StandardCharsets.UTF_8));

        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        String fileName = imageStorageService.uploadImage(file);

        Assertions.assertTrue(fileName.endsWith(".jpg"));
        verify(rustfsClient).putObject(any(PutObjectArgs.class));
    }

    // Мусорный Content-Type: 400, и хранилище не вызывается вовсе.
    @Test
    void uploadImageInvalidContentType() {
        MockMultipartFile file = new MockMultipartFile("file", "x.txt", "text/plain",
                "data".getBytes(StandardCharsets.UTF_8));

        Assertions.assertThrows(BadInputDataException.class, () -> imageStorageService.uploadImage(file));
        verifyNoInteractions(rustfsClient);
    }

    // Content-Type отсутствует: 400, а не NPE/500.
    @Test
    void uploadImageNullContentType() {
        MockMultipartFile file = new MockMultipartFile("file", "picture.png", null, new byte[]{1});

        Assertions.assertThrows(BadInputDataException.class, () -> imageStorageService.uploadImage(file));
        verifyNoInteractions(rustfsClient);
    }

    // Пустой файл: 400, а не пустой объект в хранилище.
    @Test
    void uploadImageEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "picture.png", "image/png", new byte[0]);

        Assertions.assertThrows(BadInputDataException.class, () -> imageStorageService.uploadImage(file));
        verifyNoInteractions(rustfsClient);
    }

    // Сбой putObject — серверная проблема: StorageException (500), не 400.
    @Test
    void uploadImagePutObjectFails() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        when(rustfsClient.putObject(any(PutObjectArgs.class))).thenThrow(new IOException("Соединение сброшено"));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.uploadImage(pngFile()));
    }

    // Сбой проверки бакета — StorageException (500), загрузки не было.
    @Test
    void uploadImageBucketCheckFails() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenThrow(new IOException("Превышено время ожидания"));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.uploadImage(pngFile()));
        verify(rustfsClient, never()).putObject(any(PutObjectArgs.class));
    }

    // Файл не читается (сетевая ошибка/битый поток) — серверная проблема:
    // StorageException (500), а не 400 (файл-то корректный).
    @Test
    void uploadImageReadFails() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getContentType()).thenReturn("image/png");
        when(file.isEmpty()).thenReturn(false);
        // Чтение потока падает IOException.
        when(file.getInputStream()).thenThrow(new IOException("Не удалось прочитать файл"));
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.uploadImage(file));
        // Объект в хранилище не создавался.
        verify(rustfsClient, never()).putObject(any(PutObjectArgs.class));
    }

    // Ошибка создания бакета без тела ответа (code == null) — это не гонка
    // за бакет, а настоящий сбой: StorageException (500).
    @Test
    void uploadImageBucketErrorWithoutErrorResponseFails() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        // Ответ хранилища без тела: код ошибки неизвестен.
        ErrorResponseException bucketError = mock(ErrorResponseException.class);
        when(bucketError.errorResponse()).thenReturn(null);
        doThrow(bucketError).when(rustfsClient).makeBucket(any(MakeBucketArgs.class));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.uploadImage(pngFile()));
        verify(rustfsClient, never()).putObject(any(PutObjectArgs.class));
    }

    // Ошибка создания бакета с незнакомым кодом (например, AccessDenied) —
    // это сбой, а не «бакет уже есть»: StorageException (500).
    @Test
    void uploadImageBucketErrorWithUnknownCodeFails() throws Exception {
        when(rustfsClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        doThrow(new ErrorResponseException(
                new ErrorResponse("AccessDenied", "Доступ запрещён", "test-bucket", null, null, null, null),
                null, null))
                .when(rustfsClient).makeBucket(any(MakeBucketArgs.class));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.uploadImage(pngFile()));
        verify(rustfsClient, never()).putObject(any(PutObjectArgs.class));
    }

    // Presigned-ссылка: значение presign-клиента возвращается наружу без изменений.
    @Test
    void getPresignedUrlDelegatesToClient() throws Exception {
        when(presignRustfsClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenReturn("http://public/images/uuid.png");

        Assertions.assertEquals("http://public/images/uuid.png", imageStorageService.getPresignedUrl("uuid.png"));
    }

    // Сбой подписания ссылки — StorageException (500).
    @Test
    void getPresignedUrlFails() throws Exception {
        when(presignRustfsClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenThrow(new IOException("Неверный ключ"));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.getPresignedUrl("uuid.png"));
    }

    // Удаление: запрос делегируется API-клиенту с точным именем объекта.
    @Test
    void deleteImageDelegatesToClient() throws Exception {
        imageStorageService.deleteImage("uuid.png");
        verify(rustfsClient).removeObject(any(RemoveObjectArgs.class));
    }

    // Сбой удаления — StorageException (500).
    @Test
    void deleteImageFails() throws Exception {
        doThrow(new IOException("Соединение отклонено")).when(rustfsClient).removeObject(any(RemoveObjectArgs.class));

        Assertions.assertThrows(StorageException.class, () -> imageStorageService.deleteImage("uuid.png"));
    }
}
