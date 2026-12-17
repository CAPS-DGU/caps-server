package kr.dgucaps.caps.domain.file.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import kr.dgucaps.caps.domain.auth.dto.CustomOAuth2User;
import kr.dgucaps.caps.domain.blog.repository.BlogFileRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogImageRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogPostRepository;
import kr.dgucaps.caps.domain.file.dto.request.PresignedUrlRequest;
import kr.dgucaps.caps.domain.file.service.FileService;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.global.common.SuccessResponse;
import kr.dgucaps.caps.global.error.ErrorCode;
import kr.dgucaps.caps.global.error.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/files")
@Validated
public class FileController implements FileApi {

    private final FileService fileService;
    private final BlogFileRepository blogFileRepository;
    private final BlogImageRepository blogImageRepository;
    private final BlogPostRepository blogPostRepository;

    // Presigned URL 발급 (파일 업로드용)
    @Override
    @PreAuthorize("hasAnyRole('MEMBER', 'GRADUATE', 'COUNCIL', 'PRESIDENT', 'ADMIN')")
    @PostMapping("/presigned-url")
    public ResponseEntity<SuccessResponse<?>> getPresignedUrl(
            @Valid @RequestBody PresignedUrlRequest request) {
        // 블로그·장부 자산은 해당 기능을 관리할 수 있는 운영진만 업로드할 수 있다.
        String key = request.fileName();
        if (key != null && (key.startsWith("blog/") || key.startsWith("ledger/")) && !hasManageRole()) {
            throw new ForbiddenException(ErrorCode.FORBIDDEN);
        }
        Map<String, String> result = fileService.generatePresignedUploadUrl(
                request.fileName(),
                request.fileType()
        );
        return SuccessResponse.ok(result);
    }

    // Presigned URL 발급 (다운로드용) — ledger, Report: MEMBER 이상
    @Override
    @PreAuthorize("hasAnyRole('MEMBER', 'GRADUATE', 'COUNCIL', 'PRESIDENT', 'ADMIN')")
    @GetMapping("/presigned-url")
    public ResponseEntity<SuccessResponse<?>> getPresignedDownloadUrl(
            @RequestParam("key") @NotBlank String fileKey,
            @RequestParam(name = "download", defaultValue = "false") boolean download) {
        // 장부 첨부는 회원 이상, 블로그·신고 첨부는 운영진만 임의 키로 조회할 수 있다.
        boolean ledgerKey = fileKey.startsWith("ledger/");
        boolean manageKey = (fileKey.startsWith("blog/") || fileKey.startsWith("report/")) && hasManageRole();
        if (!ledgerKey && !manageKey) {
            throw new ForbiddenException(ErrorCode.FORBIDDEN);
        }
        String presignedUrl = fileService.generatePresignedDownloadUrl(fileKey, download);
        return SuccessResponse.ok(Map.of("downloadURL", presignedUrl));
    }

    // 블로그 첨부파일·본문 이미지·썸네일 조회/다운로드 — (비로그인 포함) 공개
    @Override
    @GetMapping("/blog/presigned-url")
    public ResponseEntity<SuccessResponse<?>> getBlogPresignedDownloadUrl(
            @RequestParam("key") @NotBlank String fileKey,
            @RequestParam(name = "download", defaultValue = "false") boolean download) {
        if (!isBlogAsset(fileKey)) {
            throw new ForbiddenException(ErrorCode.FORBIDDEN);
        }
        String presignedUrl = fileService.generatePresignedDownloadUrl(fileKey, download);
        return SuccessResponse.ok(Map.of("downloadURL", presignedUrl));
    }

    // 파일 삭제 (임의 삭제 방지를 위해 운영진만 허용)
    @Override
    @PreAuthorize("hasAnyRole('COUNCIL', 'PRESIDENT', 'ADMIN')")
    @DeleteMapping
    public ResponseEntity<Void> deleteFile(
            @RequestParam("key") @NotBlank String fileKey) {
        fileService.deleteFile(fileKey);
        return SuccessResponse.noContent();
    }

    // 블로그에 등록된 첨부파일·본문 이미지·썸네일인지 확인
    private boolean isBlogAsset(String fileKey) {
        return blogFileRepository.existsByFileUrl(fileKey)
                || blogImageRepository.existsByFileUrl(fileKey)
                || blogPostRepository.existsByThumbnailUrl(fileKey);
    }

    private boolean hasManageRole() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomOAuth2User customUser)) {
            return false;
        }
        Role role = customUser.authDto().role();
        return role == Role.COUNCIL || role == Role.PRESIDENT || role == Role.ADMIN;
    }
}
