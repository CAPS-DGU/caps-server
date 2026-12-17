package kr.dgucaps.caps.domain.file.controller;

import kr.dgucaps.caps.domain.blog.repository.BlogFileRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogImageRepository;
import kr.dgucaps.caps.domain.blog.repository.BlogPostRepository;
import kr.dgucaps.caps.domain.file.service.FileService;
import kr.dgucaps.caps.domain.ledger.entity.Ledger;
import kr.dgucaps.caps.domain.ledger.repository.LedgerRepository;
import kr.dgucaps.caps.domain.member.entity.Member;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.domain.member.repository.MemberRepository;
import kr.dgucaps.caps.domain.report.repository.ReportFileRepository;
import kr.dgucaps.caps.global.error.exception.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileControllerAuthorizationTest {

    private final FileService fileService = mock(FileService.class);
    private final BlogFileRepository blogFileRepository = mock(BlogFileRepository.class);
    private final BlogImageRepository blogImageRepository = mock(BlogImageRepository.class);
    private final BlogPostRepository blogPostRepository = mock(BlogPostRepository.class);
    private final ReportFileRepository reportFileRepository = mock(ReportFileRepository.class);
    private final LedgerRepository ledgerRepository = mock(LedgerRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);

    private FileController controller;

    @BeforeEach
    void setUp() {
        controller = new FileController(
                fileService, blogFileRepository, blogImageRepository, blogPostRepository,
                reportFileRepository, ledgerRepository, memberRepository
        );
        when(fileService.validateStoredKey(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(blogPostRepository.findOwnerIdsByThumbnailUrl(anyString())).thenReturn(List.of());
        when(blogImageRepository.findOwnerIdsByFileUrl(anyString())).thenReturn(List.of());
        when(blogFileRepository.findOwnerIdsByFileUrl(anyString())).thenReturn(List.of());
        when(reportFileRepository.findOwnerIdsByFileUrl(anyString())).thenReturn(List.of());
        when(ledgerRepository.findAll()).thenReturn(List.of());
    }

    private Member member(long id, Role role) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(id);
        when(member.getRole()).thenReturn(role);
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));
        return member;
    }

    @Test
    void councilCannotDeleteAnotherMembersBlogAsset() {
        member(1L, Role.COUNCIL);
        String key = "blog/other.png";
        when(blogImageRepository.findOwnerIdsByFileUrl(key)).thenReturn(List.of(2L));

        assertThatThrownBy(() -> controller.deleteFile(1L, key))
                .isInstanceOf(ForbiddenException.class);
        verify(fileService, never()).deleteFile(key);
    }

    @Test
    void councilCanDeleteOwnBlogAsset() {
        member(1L, Role.COUNCIL);
        String key = "blog/mine.png";
        when(blogImageRepository.findOwnerIdsByFileUrl(key)).thenReturn(List.of(1L));

        assertThatCode(() -> controller.deleteFile(1L, key)).doesNotThrowAnyException();
        verify(fileService).deleteFile(key);
    }

    @Test
    void councilCannotDeleteReportAsset() {
        member(1L, Role.COUNCIL);
        String key = "report/file.pdf";
        when(reportFileRepository.findOwnerIdsByFileUrl(key)).thenReturn(List.of(5L));

        assertThatThrownBy(() -> controller.deleteFile(1L, key))
                .isInstanceOf(ForbiddenException.class);
        verify(fileService, never()).deleteFile(key);
    }

    @Test
    void councilCanDeleteLedgerReferencedAsset() {
        member(1L, Role.COUNCIL);
        String key = "ledger/ledger.xlsx";
        Ledger ledger = mock(Ledger.class);
        when(ledger.getFileUrls()).thenReturn(List.of(key));
        when(ledgerRepository.findAll()).thenReturn(List.of(ledger));

        assertThatCode(() -> controller.deleteFile(1L, key)).doesNotThrowAnyException();
        verify(fileService).deleteFile(key);
    }

    @Test
    void councilCannotDeleteUnreferencedBlogObjectButAdminCan() {
        member(1L, Role.COUNCIL);
        String key = "blog/orphan.png";
        assertThatThrownBy(() -> controller.deleteFile(1L, key))
                .isInstanceOf(ForbiddenException.class);

        member(9L, Role.ADMIN);
        assertThatCode(() -> controller.deleteFile(9L, key)).doesNotThrowAnyException();
        verify(fileService).deleteFile(key);
    }
}
