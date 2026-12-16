package kr.dgucaps.caps.global.config.auth.jwt;

import kr.dgucaps.caps.domain.auth.dto.CustomOAuth2User;
import kr.dgucaps.caps.domain.member.entity.Member;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.domain.member.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private final JwtProvider jwtProvider = mock(JwtProvider.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtProvider, memberRepository);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest requestWithToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer test-token");
        return request;
    }

    @Test
    void usesDatabaseRoleInsteadOfTokenRoleClaim() throws Exception {
        when(jwtProvider.validateAccessToken("test-token")).thenReturn("ACCESS");
        when(jwtProvider.getMemberId("test-token")).thenReturn(1L);

        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getKakaoId()).thenReturn("kakao-1");
        when(member.getName()).thenReturn("tester");
        when(member.getRole()).thenReturn(Role.MEMBER);
        when(member.isDeleted()).thenReturn(false);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        filter.doFilter(requestWithToken(), new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_ACCESS", "ROLE_MEMBER")
                .doesNotContain("ROLE_ADMIN");
        assertThat(authentication.getPrincipal()).isInstanceOf(CustomOAuth2User.class);
        assertThat(((CustomOAuth2User) authentication.getPrincipal()).authDto().role()).isEqualTo(Role.MEMBER);
    }

    @Test
    void doesNotAuthenticateDeletedMember() throws Exception {
        when(jwtProvider.validateAccessToken("test-token")).thenReturn("ACCESS");
        when(jwtProvider.getMemberId("test-token")).thenReturn(2L);

        Member member = mock(Member.class);
        when(member.isDeleted()).thenReturn(true);
        when(memberRepository.findById(2L)).thenReturn(Optional.of(member));

        filter.doFilter(requestWithToken(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void doesNotAuthenticateUnknownMember() throws Exception {
        when(jwtProvider.validateAccessToken("test-token")).thenReturn("ACCESS");
        when(jwtProvider.getMemberId("test-token")).thenReturn(3L);
        when(memberRepository.findById(3L)).thenReturn(Optional.empty());

        filter.doFilter(requestWithToken(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
