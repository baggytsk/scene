package scene.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import scene.common.error.ErrorCode;
import scene.common.error.ProblemWriter;
import scene.user.UserStatus;

/**
 * 토큰의 공개 ID로 회원의 **지금** 상태를 DB에서 읽어 권한으로 바꾼다.
 * 상태를 토큰에만 실으면 정지 · 탈퇴 신청 뒤에도 Access가 만료(30분)까지 통한다.
 *
 * <p>같은 조회에서 그 토큰의 로그인 세션도 본다. 로그아웃 · 재사용 감지로 세션을 끊으면 Access도 다음 요청부터 401이다.
 *
 * <p>없는 회원 · 탈퇴 완료 · 끊기거나 절대 수명이 지난 세션은 401 SESSION_ENDED를 바로 쓰고 멈춘다.
 * 웹은 끊긴 쿠키도 함께 지운다. 남아 있으면 로그인 없이 보는 화면까지 Access 만료(30분) 동안 401이다.
 * 정지 · 탈퇴 대기는 인증은 하고 경로 규칙이 허용한 곳만 통과한다 (거부 code는 {@link DenialCodes}).
 */
final class MemberStatusFilter extends OncePerRequestFilter {

    private final MemberStatusReader reader;
    private final ProblemWriter problemWriter;
    private final Clock clock;

    MemberStatusFilter(MemberStatusReader reader, ProblemWriter problemWriter, Clock clock) {
        this.reader = reader;
        this.problemWriter = problemWriter;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof TokenHolder holder) {
            Optional<MemberStatusReader.Member> member = reader.read(holder.userPublicId(), holder.sessionPublicId());
            if (member.isEmpty() || member.get().status() == UserStatus.WITHDRAWN
                    || !member.get().sessionOpen(clock.instant())) {
                SecurityContextHolder.clearContext();
                if (AccessTokenFilter.cookieValue(request, AuthCookies.ACCESS) != null) {
                    response.addHeader(HttpHeaders.SET_COOKIE, AuthCookies.clearAccess().toString());
                    response.addHeader(HttpHeaders.SET_COOKIE, AuthCookies.clearRefresh().toString());
                }
                problemWriter.write(request, response, ErrorCode.SESSION_ENDED);
                return;
            }
            SceneAuthentication authentication =
                    new SceneAuthentication(member.get().id(), holder.userPublicId(), member.get().status(),
                            member.get().sessionId(), member.get().serviceAdmin());
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        chain.doFilter(request, response);
    }
}
