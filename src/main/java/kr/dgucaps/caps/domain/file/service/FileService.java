package kr.dgucaps.caps.domain.file.service;

import kr.dgucaps.caps.global.error.ErrorCode;
import kr.dgucaps.caps.global.error.exception.ConflictException;
import kr.dgucaps.caps.global.error.exception.InvalidValueException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {

    private static final Set<String> ALLOWED_PREFIXES = Set.of("blog/", "ledger/", "report/");
    private static final Set<String> BLOCKED_CONTENT_TYPES = Set.of(
            "text/html",
            "application/xhtml+xml",
            "image/svg+xml",
            "text/javascript",
            "application/javascript",
            "application/x-javascript",
            "application/x-sh"
    );

    private final S3Client s3Client;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    @Value("${aws.s3.region}")
    private String region;

    /**
     * Presigned URL 발급 (업로드용)
     * @param fileName 파일명 (blog/, ledger/, report/ 하위 경로)
     * @param fileType 파일 MIME 타입
     * @return Presigned URL과 서버가 확정한 파일 키를 포함한 Map
     */
    public Map<String, String> generatePresignedUploadUrl(String fileName, String fileType) {
        String key = normalizeUploadKey(fileName);
        String contentType = validateContentType(fileType);

        if (objectExists(key)) {
            throw new ConflictException(ErrorCode.CONFLICT);
        }

        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .contentType(contentType)
                    .build();

            try (S3Presigner presigner = S3Presigner.builder().region(Region.of(region)).build()) {
                PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMinutes(5)) // 5분 유효
                        .putObjectRequest(putObjectRequest)
                        .build();

                PresignedPutObjectRequest presignedRequest = presigner.presignPutObject(presignRequest);
                String presignedUrl = presignedRequest.url().toString();

                log.info("Presigned URL 생성 완료: fileName={}, fileType={}", key, contentType);
                return Map.of(
                        "uploadURL", presignedUrl,
                        "fileName", key
                );
            }
        } catch (Exception e) {
            log.error("Presigned URL 생성 실패: fileName={}, fileType={}", key, contentType, e);
            throw new RuntimeException("Presigned URL 생성에 실패했습니다.", e);
        }
    }

    /**
     * Presigned URL 발급 (다운로드용)
     * @param fileKey 파일 키 (경로)
     * @param hasAttachment
     * @return Presigned URL
     */
    public String generatePresignedDownloadUrl(String fileKey, boolean hasAttachment) {
        String key = validateStoredKey(fileKey);

        try {
            GetObjectRequest.Builder requestBuilder = GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key);

            if (hasAttachment){
                String fileName = extractOriginalFileName(key);

                String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8)
                        .replace("+", "%20")
                        .replace("*", "%2A")
                        .replace("%7E", "~");

                requestBuilder.responseContentDisposition("attachment; filename*=UTF-8''"+encodedFileName);
            }

            GetObjectRequest getObjectRequest = requestBuilder.build();

            try (S3Presigner presigner = S3Presigner.builder().region(Region.of(region)).build()) {
                GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMinutes(15)) // 15분 유효
                        .getObjectRequest(getObjectRequest)
                        .build();

                PresignedGetObjectRequest presignedRequest = presigner.presignGetObject(presignRequest);
                String presignedUrl = presignedRequest.url().toString();

                log.info("Presigned URL 생성 완료 (다운로드): fileKey={}", key);
                return presignedUrl;
            }
        } catch (Exception e) {
            log.error("Presigned URL 생성 실패 (다운로드): fileKey={}", key, e);
            throw new RuntimeException("Presigned URL 생성에 실패했습니다.", e);
        }
    }

    /**
     * S3에서 파일 삭제
     * @param fileKey 삭제할 파일의 키 (경로)
     */
    public void deleteFile(String fileKey) {
        String key = validateStoredKey(fileKey);
        try {
            DeleteObjectRequest deleteObjectRequest = DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .build();

            s3Client.deleteObject(deleteObjectRequest);
            log.info("파일 삭제 완료: fileKey={}", key);
        } catch (Exception e) {
            log.error("파일 삭제 실패: fileKey={}", key, e);
            throw new RuntimeException("파일 삭제에 실패했습니다.", e);
        }
    }

    private String normalizeUploadKey(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        String key = fileName.trim();
        if (key.length() > 256 || !isSafeKey(key)) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }

        boolean hasAllowedPrefix = ALLOWED_PREFIXES.stream().anyMatch(key::startsWith);
        if (!hasAllowedPrefix) {
            // 접두사가 없는 레거시 파일명은 report/ 아래 임의 키로 보관한다.
            String base = key.replaceAll("[^\\p{L}\\p{N}._-]", "_");
            if (base.isBlank() || base.equals(".") || base.equals("..")) {
                throw new InvalidValueException(ErrorCode.BAD_REQUEST);
            }
            return "report/" + UUID.randomUUID() + "_" + base;
        }

        String rest = key.substring(key.indexOf('/') + 1);
        if (rest.isBlank() || rest.endsWith("/")) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        return key;
    }

    private String validateStoredKey(String fileKey) {
        if (fileKey == null || fileKey.isBlank()) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        String key = fileKey.trim();
        if (key.length() > 256 || !isSafeKey(key)) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        if (ALLOWED_PREFIXES.stream().noneMatch(key::startsWith)) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        String rest = key.substring(key.indexOf('/') + 1);
        if (rest.isBlank() || rest.endsWith("/")) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        return key;
    }

    private boolean isSafeKey(String key) {
        return !key.startsWith("/")
                && !key.contains("..")
                && !key.contains("\\")
                && !key.contains("//")
                && key.chars().noneMatch(Character::isISOControl);
    }

    private String validateContentType(String fileType) {
        String type = (fileType == null || fileType.isBlank())
                ? "application/octet-stream"
                : fileType.trim().toLowerCase(Locale.ROOT);
        int semicolon = type.indexOf(';');
        if (semicolon >= 0) {
            type = type.substring(0, semicolon).trim();
        }
        if (BLOCKED_CONTENT_TYPES.contains(type)) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        return type;
    }

    private boolean objectExists(String key) {
        try {
            s3Client.headObject(HeadObjectRequest.builder().bucket(bucketName).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw e;
        }
    }

    /**
     * fileKey에서 fileName 추출
     * @param fileKey
     * @return fileName
     */
    private String extractOriginalFileName(String fileKey) {
        String fileName = fileKey.substring(fileKey.lastIndexOf("/") + 1);
        return fileName.replaceFirst("^\\d+_\\d+_", "");
    }

}
