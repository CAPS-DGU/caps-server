package kr.dgucaps.caps.domain.blog.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kr.dgucaps.caps.domain.blog.entity.BlogCategory;
import kr.dgucaps.caps.domain.blog.entity.BlogPost;
import kr.dgucaps.caps.domain.member.entity.Member;

import java.util.List;

public record CreateOrModifyBlogRequest(
        @NotBlank String title,
        String subtitle,
        @NotBlank String content,
        String thumbnailUrl,
        @NotNull BlogCategory category,
        @NotNull Boolean isPrivate,
        // 작성자 이름·기수는 서버의 인증된 회원 정보를 사용한다. (기존 클라이언트 호환을 위해 필드는 유지)
        Float writerGrade,
        String writerName,
        List<String> fileUrls,
        List<String> imageUrls
) {
    public BlogPost toEntity(Member member) {
        return BlogPost.builder()
                .member(member)
                .title(title)
                .subtitle(subtitle)
                .content(content)
                .thumbnailUrl(thumbnailUrl)
                .category(category)
                .isPrivate(isPrivate)
                .writerGrade(member.getGrade() != null ? member.getGrade() : 0f)
                .writerName(member.getName())
                .build();
    }
}
