package kr.dgucaps.caps.global.config.auth.jwt;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.dgucaps.caps.domain.auth.dto.AuthDto;
import kr.dgucaps.caps.domain.auth.dto.CustomOAuth2User;
import kr.dgucaps.caps.domain.member.entity.Member;
import kr.dgucaps.caps.domain.member.entity.Role;
import kr.dgucaps.caps.domain.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String AUTHORIZATION = "Authorization";
    private static final String BEARER = "Bearer ";
    private static final String ACCESS_TOKEN = "accessToken";

    private final JwtProvider jwtProvider;
    private final MemberRepository memberRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null) {
            String purpose = jwtProvider.validateAccessToken(token);

            List<GrantedAuthority> authorities = new ArrayList<>();
            Authentication authentication = null;

            if ("ACCESS".equals(purpose)) {
                Long memberId = jwtProvider.getMemberId(token);
                Member member = memberId == null ? null : memberRepository.findById(memberId).orElse(null);

                // 토큰의 role 클레임이 아니라 DB의 현재 역할과 삭제 여부를 신뢰한다.
                if (member != null && !member.isDeleted()) {
                    Role memberRole = member.getRole();
                    authorities.add(new SimpleGrantedAuthority("ROLE_ACCESS"));
                    if (memberRole != null) {
                        authorities.add(memberRole);
                    }
                    AuthDto authDto = AuthDto.of(member.getId(), member.getKakaoId(), member.getName(), memberRole);
                    CustomOAuth2User principal = new CustomOAuth2User(authDto);
                    authentication = new UsernamePasswordAuthenticationToken(principal, token, authorities);
                }
            } else if ("CONSENT".equals(purpose)) {
                Long memberId = jwtProvider.getMemberId(token);
                if (memberId != null) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_CONSENT"));
                    AuthDto authDto = AuthDto.builder().memberId(memberId).build();
                    CustomOAuth2User principal = new CustomOAuth2User(authDto);
                    authentication = new UsernamePasswordAuthenticationToken(principal, token, authorities);
                }
            }

            if (authentication != null) {
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }
        filterChain.doFilter(request, response);
    }

    public String resolveToken(HttpServletRequest request) {
        // Authorization 헤더에서 토큰 가져오기
        String bearerToken = request.getHeader(AUTHORIZATION);
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith(BEARER)) {
            return bearerToken.substring(BEARER.length());
        }

        // 쿠키에서 토큰 가져오기
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (cookie.getName().equals(ACCESS_TOKEN)) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
