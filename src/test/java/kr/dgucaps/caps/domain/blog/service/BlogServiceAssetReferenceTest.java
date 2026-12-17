package kr.dgucaps.caps.domain.blog.service;

import kr.dgucaps.caps.domain.blog.dto.request.CreateOrModifyBlogRequest;
import kr.dgucaps.caps.domain.blog.entity.BlogCategory;
import kr.dgucaps.caps.domain.blog.entity.BlogPost;
import kr.dgucaps.caps.domain.blog.repository.BlogFileRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogImageRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogPostRepository;
import kr.dgucaps.caps.domain.member.entity.Member;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.domain.member.repository.MemberRepository;
import kr.dgucaps.caps.global.error.exception.InvalidValueException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlogServiceAssetReferenceTest {

    private final BlogPostRepository blogPostRepository = mock(BlogPostRepository.class);
    private final BlogImageRepository blogImageRepository = mock(BlogImageRepository.class);
    private final BlogFileRepository blogFileRepository = mock(BlogFileRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

    private BlogService blogService;

    @BeforeEach
    void setUp() {
        blogService = new BlogService(
                blogPostRepository, blogImageRepository, blogFileRepository, memberRepository, publisher
        );
        when(blogPostRepository.existsByThumbnailUrl(any())).thenReturn(false);
        when(blogImageRepository.existsByFileUrl(any())).thenReturn(false);
        when(blogFileRepository.existsByFileUrl(any())).thenReturn(false);
        Member requester = member(1L, Role.COUNCIL);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(requester));
    }

    private Member member(long id, Role role) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(id);
        when(member.getRole()).thenReturn(role);
        when(member.getName()).thenReturn("tester");
        when(member.getGrade()).thenReturn(37f);
        return member;
    }

    private CreateOrModifyBlogRequest request(String thumbnailUrl, List<String> imageUrls) {
        return new CreateOrModifyBlogRequest(
                "title", "subtitle", "content", thumbnailUrl, BlogCategory.TECH, true, 37f, "tester",
                List.of(), imageUrls
        );
    }

    @Test
    void createRejectsNonBlogKey() {
        assertThatThrownBy(() -> blogService.createBlog(1L, request("ledger/ledger.xlsx", List.of())))
                .isInstanceOf(InvalidValueException.class);
        verify(blogPostRepository, never()).save(any());
    }

    @Test
    void createRejectsBlogKeyAlreadyReferencedByAnotherPost() {
        String key = "blog/other.png";
        when(blogImageRepository.existsByFileUrl(key)).thenReturn(true);

        assertThatThrownBy(() -> blogService.createBlog(1L, request(null, List.of(key))))
                .isInstanceOf(InvalidValueException.class);
        verify(blogPostRepository, never()).save(any());
    }

    @Test
    void modifyRejectsKeyReferencedByAnotherPost() {
        Member author = member(1L, Role.COUNCIL);
        BlogPost post = mock(BlogPost.class);
        when(post.getMember()).thenReturn(author);
        when(blogPostRepository.findWithDetailsById(10)).thenReturn(Optional.of(post));
        String key = "blog/other.png";
        when(blogImageRepository.existsByFileUrlExcludingBlog(key, 10)).thenReturn(true);

        assertThatThrownBy(() -> blogService.modifyBlog(10, 1L, request(null, List.of(key))))
                .isInstanceOf(InvalidValueException.class);
        verify(publisher, never()).publishEvent(any());
    }
}
