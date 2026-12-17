package kr.dgucaps.caps.domain.blog.service;

import kr.dgucaps.caps.domain.auth.dto.CustomOAuth2User;
import kr.dgucaps.caps.domain.blog.dto.request.CreateOrModifyBlogRequest;
import kr.dgucaps.caps.domain.blog.dto.response.BlogDetailResponse;
import kr.dgucaps.caps.domain.blog.dto.response.BlogListResponse;
import kr.dgucaps.caps.domain.blog.dto.response.BlogResponse;
import kr.dgucaps.caps.domain.blog.entity.BlogCategory;
import kr.dgucaps.caps.domain.blog.entity.BlogFile;
import kr.dgucaps.caps.domain.blog.entity.BlogImage;
import kr.dgucaps.caps.domain.blog.entity.BlogPost;
import kr.dgucaps.caps.domain.blog.integration.BlogS3FilesDeletedEvent;
import kr.dgucaps.caps.domain.blog.repository.BlogFileRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogImageRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogPostRepository;
import kr.dgucaps.caps.domain.member.entity.Member;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.domain.member.repository.MemberRepository;
import kr.dgucaps.caps.global.error.ErrorCode;
import kr.dgucaps.caps.global.error.exception.EntityNotFoundException;
import kr.dgucaps.caps.global.error.exception.ForbiddenException;
import kr.dgucaps.caps.global.error.exception.InvalidValueException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BlogService {

    private static final int PAGE_SIZE = 12;

    private final BlogPostRepository blogPostRepository;
    private final BlogImageRepository blogImageRepository;
    private final BlogFileRepository blogFileRepository;
    private final MemberRepository memberRepository;
    private final ApplicationEventPublisher publisher;

    // 카테고리·권한별 게시물 목록 조회
    public Page<BlogListResponse> getBlogsByPage(BlogCategory category, int page) {
        Pageable pageable = PageRequest.of(page, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<BlogPost> blogPage = findBlogs(category, pageable);
        return blogPage.map(BlogListResponse::from);
    }

    // 게시물 상세 조회 및 조회수 증가
    @Transactional
    public BlogDetailResponse getBlogById(Integer blogId) {
        BlogPost blogPost = blogPostRepository.findWithDetailsById(blogId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.BLOG_NOT_FOUND));
        validatePrivateAccess(blogPost);
        blogPost.increaseViewCount();
        return BlogDetailResponse.from(blogPost);
    }

    // 게시물 작성
    @Transactional
    public BlogResponse createBlog(Long memberId, CreateOrModifyBlogRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.MEMBER_NOT_FOUND));
        validateBlogKeys(request.thumbnailUrl(), request.fileUrls(), request.imageUrls());
        validateBlogAssetReferences(null, request.thumbnailUrl(), request.fileUrls(), request.imageUrls());
        BlogPost blogPost = request.toEntity(member);
        attachFiles(blogPost, request.fileUrls());
        attachImages(blogPost, request.imageUrls());
        return BlogResponse.from(blogPostRepository.save(blogPost));
    }

    // 게시물 수정
    @Transactional
    public BlogResponse modifyBlog(Integer blogId, Long memberId, CreateOrModifyBlogRequest request) {
        BlogPost blogPost = blogPostRepository.findWithDetailsById(blogId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.BLOG_NOT_FOUND));
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.MEMBER_NOT_FOUND));
        validateManagePermission(blogPost, requester);
        validateBlogKeys(request.thumbnailUrl(), request.fileUrls(), request.imageUrls());
        validateBlogAssetReferences(blogId, request.thumbnailUrl(), request.fileUrls(), request.imageUrls());

        // 교체 전 URL 보관 (S3 정리 비교용)
        List<String> oldFileUrls = blogPost.getFiles().stream().map(BlogFile::getFileUrl).toList();
        List<String> oldImageUrls = blogPost.getImages().stream().map(BlogImage::getFileUrl).toList();
        String oldThumbnailUrl = blogPost.getThumbnailUrl();

        // 본문 필드 갱신 (작성자 이름·기수는 기존 게시물의 값을 유지한다)
        blogPost.update(
                request.title(),
                request.subtitle(),
                request.content(),
                request.thumbnailUrl(),
                request.category(),
                request.isPrivate(),
                blogPost.getWriterGrade(),
                blogPost.getWriterName()
        );

        List<String> urlsToDelete = new ArrayList<>();

        // 첨부파일 전체 교체 (null이면 기존 유지)
        if (request.fileUrls() != null) {
            urlsToDelete.addAll(collectRemovedUrls(oldFileUrls, request.fileUrls()));
            blogPost.clearFiles();
            attachFiles(blogPost, request.fileUrls());
        }
        // 본문 이미지 전체 교체 (null이면 기존 유지)
        if (request.imageUrls() != null) {
            urlsToDelete.addAll(collectRemovedUrls(oldImageUrls, request.imageUrls()));
            blogPost.clearImages();
            attachImages(blogPost, request.imageUrls());
        }
        // 썸네일 교체 시 기존 URL 삭제
        if (!Objects.equals(oldThumbnailUrl, request.thumbnailUrl()) && oldThumbnailUrl != null) {
            urlsToDelete.add(oldThumbnailUrl);
        }

        publishS3DeleteEvent(urlsToDelete);
        return BlogResponse.from(blogPost);
    }

    // 게시물 삭제
    @Transactional
    public void deleteBlog(Integer blogId, Long memberId) {
        BlogPost blogPost = blogPostRepository.findWithDetailsById(blogId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.BLOG_NOT_FOUND));
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new EntityNotFoundException(ErrorCode.MEMBER_NOT_FOUND));
        validateManagePermission(blogPost, requester);

        List<String> urlsToDelete = new ArrayList<>();
        blogPost.getFiles().stream().map(BlogFile::getFileUrl).forEach(urlsToDelete::add);
        blogPost.getImages().stream().map(BlogImage::getFileUrl).forEach(urlsToDelete::add);
        if (blogPost.getThumbnailUrl() != null) {
            urlsToDelete.add(blogPost.getThumbnailUrl());
        }

        blogPostRepository.delete(blogPost);
        publishS3DeleteEvent(urlsToDelete);
    }

    // 첨부파일 연결
    private void attachFiles(BlogPost blogPost, List<String> fileUrls) {
        if (fileUrls == null) {
            return;
        }
        for (int i = 0; i < fileUrls.size(); i++) {
            blogPost.addFile(fileUrls.get(i), i);
        }
    }

    // 본문 이미지 연결
    private void attachImages(BlogPost blogPost, List<String> imageUrls) {
        if (imageUrls == null) {
            return;
        }
        for (int i = 0; i < imageUrls.size(); i++) {
            blogPost.addImage(imageUrls.get(i), i);
        }
    }

    // 제거된 URL 수집
    private List<String> collectRemovedUrls(List<String> oldUrls, List<String> newUrls) {
        return oldUrls.stream()
                .filter(oldUrl -> !newUrls.contains(oldUrl))
                .toList();
    }

    // S3 삭제 이벤트 발행
    private void publishS3DeleteEvent(List<String> fileKeys) {
        if (fileKeys.isEmpty()) {
            return;
        }
        publisher.publishEvent(new BlogS3FilesDeletedEvent(fileKeys));
    }

    // 권한별 공개/비공개 범위 조회
    private Page<BlogPost> findBlogs(BlogCategory category, Pageable pageable) {
        if (hasBlogManageRole()) {
            if (category == null) {
                return blogPostRepository.findAll(pageable);
            }
            return blogPostRepository.findByCategory(category, pageable);
        }
        if (category == null) {
            return blogPostRepository.findByIsPrivateFalse(pageable);
        }
        return blogPostRepository.findByCategoryAndIsPrivateFalse(category, pageable);
    }

    // 비공개 게시물 열람 권한 검사
    private void validatePrivateAccess(BlogPost blogPost) {
        if (!blogPost.isPrivate()) {
            return;
        }
        if (!hasBlogManageRole()) {
            throw new ForbiddenException(ErrorCode.BLOG_PRIVATE);
        }
    }

    // 블로그 첨부·이미지·썸네일은 blog/ 접두사 키만 허용해 다른 기능의 S3 객체 삭제를 막는다.
    private void validateBlogKeys(String thumbnailUrl, List<String> fileUrls, List<String> imageUrls) {
        validateBlogKey(thumbnailUrl);
        if (fileUrls != null) {
            fileUrls.forEach(this::validateBlogKey);
        }
        if (imageUrls != null) {
            imageUrls.forEach(this::validateBlogKey);
        }
    }

    private void validateBlogKey(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        if (!key.startsWith("blog/")
                || key.length() > 256
                || key.startsWith("/")
                || key.contains("..")
                || key.contains("\\")
                || key.contains("//")
                || key.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
        String rest = key.substring("blog/".length());
        if (rest.isBlank() || rest.endsWith("/")) {
            throw new InvalidValueException(ErrorCode.BAD_REQUEST);
        }
    }

    // 다른 게시글이 이미 참조 중인 blog/ 키를 가져와 삭제 이벤트를 유발하지 못하게 막는다.
    private void validateBlogAssetReferences(Integer blogId, String thumbnailUrl, List<String> fileUrls, List<String> imageUrls) {
        Set<String> keys = new LinkedHashSet<>();
        if (thumbnailUrl != null && !thumbnailUrl.isBlank()) {
            keys.add(thumbnailUrl);
        }
        if (fileUrls != null) {
            fileUrls.stream().filter(key -> key != null && !key.isBlank()).forEach(keys::add);
        }
        if (imageUrls != null) {
            imageUrls.stream().filter(key -> key != null && !key.isBlank()).forEach(keys::add);
        }
        for (String key : keys) {
            boolean usedByOtherPost = blogId == null
                    ? blogPostRepository.existsByThumbnailUrl(key)
                            || blogImageRepository.existsByFileUrl(key)
                            || blogFileRepository.existsByFileUrl(key)
                    : blogPostRepository.existsByThumbnailUrlExcludingBlog(key, blogId)
                            || blogImageRepository.existsByFileUrlExcludingBlog(key, blogId)
                            || blogFileRepository.existsByFileUrlExcludingBlog(key, blogId);
            if (usedByOtherPost) {
                throw new InvalidValueException(ErrorCode.BAD_REQUEST);
            }
        }
    }

    // 게시물 수정·삭제는 작성자 본인 또는 ADMIN/PRESIDENT만 허용한다.
    private void validateManagePermission(BlogPost blogPost, Member requester) {
        boolean isAuthor = blogPost.getMember() != null
                && Objects.equals(blogPost.getMember().getId(), requester.getId());
        Role role = requester.getRole();
        boolean isAdmin = role == Role.ADMIN || role == Role.PRESIDENT;
        if (!isAuthor && !isAdmin) {
            throw new ForbiddenException(ErrorCode.FORBIDDEN);
        }
    }

    // 블로그 관리 권한 (비공개 조회, 작성/수정/삭제)
    private boolean hasBlogManageRole() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomOAuth2User customUser)) {
            return false;
        }
        Role role = customUser.authDto().role();
        return role == Role.COUNCIL || role == Role.PRESIDENT || role == Role.ADMIN;
    }
}
