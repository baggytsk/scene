package scene.common.security;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.HEAD;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 열린 경로는 모두 이 파일 한 곳에 있다. 기본은 거부(마지막 줄 denyAll)라서 새 컨트롤러를 만들고
 * 여기에 줄을 더하지 않으면 열리지 않고 막힌다 (비로그인 401 · 로그인 403 FORBIDDEN).
 *
 * <p>기능 PR은 자기 경로를 여기에 더한다. 위에서부터 처음 맞는 줄이 이기므로 좁은 경로를 먼저 쓴다.
 */
public final class SecurityRules {

    /**
     * Access 토큰을 읽지 않는 경로. 만료된 뒤에 부르는 refresh · 로그아웃 · 로그인(OAuth · 토큰 교환),
     * local 사진(이미지 요청엔 토큰이 없고, 만료 쿠키가 붙어도 401이 되지 않게),
     * 공유 페이지 · 앱 링크 확인 파일(비로그인 시선으로 그리고, 만료 쿠키가 붙어 와도 페이지가 떠야 한다)
     */
    static final RequestMatcher SKIP_ACCESS_TOKEN = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher("/auth/**"),
            PathPatternRequestMatcher.withDefaults().matcher(GET, "/local-photos/**"),
            PathPatternRequestMatcher.withDefaults().matcher("/e/*"),
            PathPatternRequestMatcher.withDefaults().matcher("/c/*"),
            PathPatternRequestMatcher.withDefaults().matcher("/.well-known/*"));

    /** 공유 페이지 · 앱 링크 확인 파일. 미리보기 봇 · 링크 검사기가 HEAD를 먼저 보내므로 GET · HEAD */
    private static final String[] SHARE_PATHS = {"/e/*", "/c/*", "/.well-known/apple-app-site-association",
            "/.well-known/assetlinks.json"};

    /** 경로의 공개 ID (UUID 문자열) */
    private static final String UUID_PATTERN = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    /** 계정 상태와 상관없이 본인이 쓸 수 있는 권한 (활동 · 탈퇴 대기 · 정지) */
    private static final String[] ANY_MEMBER =
            {SceneAuthorities.ACTIVE, SceneAuthorities.WITHDRAWAL_PENDING, SceneAuthorities.SUSPENDED};

    private SecurityRules() {
    }

    static Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry> main() {
        return auth -> auth
                // 운영 확인
                .requestMatchers(GET, "/actuator/health").permitAll()
                // 로그인 · refresh · 로그아웃: Access 대신 OAuth 응답 · 가입 토큰 · Refresh 토큰을 본다
                .requestMatchers("/auth/**").permitAll()
                // API 문서 (springdoc). 기본 꺼짐이라 local 프로필이 아니면 404
                .requestMatchers(GET, "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // local 프로필의 공개 사진 (운영은 CloudFront). 다른 프로필은 핸들러가 없어 404
                .requestMatchers(GET, "/local-photos/**").permitAll()
                // 공유 페이지(행사 · 동아리) · 앱 링크 확인 파일: 공개. ID 모양은 컨트롤러가 보고 아니면 '볼 수 없는 내용' 404
                .requestMatchers(GET, SHARE_PATHS).permitAll()
                .requestMatchers(HEAD, SHARE_PATHS).permitAll()
                // 약관 목록 (가입 화면)
                .requestMatchers(GET, "/terms").permitAll()
                // 강제 업데이트 확인 (앱을 켤 때, 로그인 전에도)
                .requestMatchers(GET, "/app/minimum-version").permitAll()
                // 켜고 끄는 기능 (앱 · 웹을 켤 때, 로그인 전에도)
                .requestMatchers(GET, "/app/features").permitAll()
                // 내 정보 보기: 탈퇴 대기 · 정지 본인도 (정지 사유 · 기간 · 복구 안내)
                .requestMatchers(GET, "/me").hasAnyAuthority(ANY_MEMBER)
                .requestMatchers(GET, "/me/nickname-check").hasAuthority(SceneAuthorities.ACTIVE)
                // 내 정보 고치기: 활동 회원만
                .requestMatchers(PUT, "/me/profile", "/me/real-name", "/me/position").hasAuthority(SceneAuthorities.ACTIVE)
                // 탈퇴 안내 · 신청: 활동 회원과 정지 회원 (취소는 다시 로그인)
                .requestMatchers(GET, "/me/withdrawal")
                        .hasAnyAuthority(SceneAuthorities.ACTIVE, SceneAuthorities.SUSPENDED)
                .requestMatchers(DELETE, "/me/withdrawal").hasAnyAuthority(ANY_MEMBER)
                .requestMatchers(POST, "/me/withdrawal")
                        .hasAnyAuthority(SceneAuthorities.ACTIVE, SceneAuthorities.SUSPENDED)
                // 사진 올리기: 활동 회원 (한도는 PhotoUploadFilter)
                .requestMatchers(POST, "/photos").hasAuthority(SceneAuthorities.ACTIVE)
                // 동아리 만들기: 활동 회원
                .requestMatchers(POST, "/clubs").hasAuthority(SceneAuthorities.ACTIVE)
                // 학교 고르기 · 동아리 찾기 · 미리보기: 공개. 미리보기는 공개 ID 모양만 (뒤에 생길 /clubs/mine 같은 경로가 열리지 않게)
                .requestMatchers(GET, "/schools", "/clubs", "/clubs/{clubId:" + UUID_PATTERN + "}").permitAll()
                // 같은 이름 확인: 활동 회원
                .requestMatchers(GET, "/clubs/name-check").hasAuthority(SceneAuthorities.ACTIVE)
                // 동아리 소개 · 이름 고치기 (이름은 메서드의 소유자 확인): 활동 회원 + 메서드의 CLUB_MANAGE
                .requestMatchers(PUT, "/clubs/{clubId}/profile", "/clubs/{clubId}/name").hasAuthority(SceneAuthorities.ACTIVE)
                // 내 동아리 · 가입 신청 · 취소 · 신청 목록 · 승인 · 거절 · 나가기 · 강퇴: 활동 회원 + 메서드의 동아리 권한
                .requestMatchers(GET, "/me/clubs", "/me/club-applications/rejected",
                        "/clubs/{clubId}/applications", "/clubs/{clubId}/applications/me",
                        "/clubs/{clubId}/join-questions", "/clubs/{clubId}/members/past").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/applications", "/clubs/{clubId}/applications/{userId}/approve",
                        "/clubs/{clubId}/applications/{userId}/reject").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/join-questions").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/applications/me", "/clubs/{clubId}/members/{userId}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                // 역할 · 가입 설정 · 역할 지정 · 소유자 넘기기 · 기록: 활동 회원 + 메서드의 동아리 권한 · 소유자 확인
                .requestMatchers(GET, "/clubs/{clubId}/roles", "/clubs/{clubId}/history/members",
                        "/clubs/{clubId}/history/roles").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/roles", "/clubs/{clubId}/owner-transfer")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/roles/order", "/clubs/{clubId}/roles/{roleId}",
                        "/clubs/{clubId}/join-settings",
                        "/clubs/{clubId}/members/roles", "/clubs/{clubId}/members/{userId}/manager")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/roles/{roleId}").hasAuthority(SceneAuthorities.ACTIVE)
                // 부원 목록 · 내 동아리 프로필 · 동아리 삭제: 활동 회원 + 메서드의 부원 확인 · 소유자 확인
                .requestMatchers(GET, "/clubs/{clubId}/members").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/members/me/profile", "/clubs/{clubId}/members/{userId}/cohort")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}").hasAuthority(SceneAuthorities.ACTIVE)
                // 연습 공간 · 예약 · 차단 시간: 활동 회원 + 메서드의 부원 · 동아리 권한 확인
                .requestMatchers(GET, "/clubs/{clubId}/resources", "/clubs/{clubId}/resources/{resourceId}/timetable",
                        "/clubs/{clubId}/reservations", "/clubs/{clubId}/reservations/{reservationId}",
                        "/clubs/{clubId}/reservations/mine", "/clubs/{clubId}/reservations/today",
                        "/clubs/{clubId}/reservations/recent-decisions", "/clubs/{clubId}/free-slots",
                        "/clubs/{clubId}/resources/{resourceId}/blocks", "/clubs/{clubId}/members/recent-partners",
                        "/clubs/{clubId}/reservation-returns", "/me/reservations").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/reservations/{reservationId}/owner",
                        "/clubs/{clubId}/reservations/{reservationId}/return")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/resources", "/clubs/{clubId}/resources/{resourceId}/blocks",
                        "/clubs/{clubId}/reservations", "/clubs/{clubId}/reservations/{reservationId}/approve",
                        "/clubs/{clubId}/reservations/{reservationId}/reject",
                        "/clubs/{clubId}/reservations/{reservationId}/return/confirm",
                        "/clubs/{clubId}/reservations/{reservationId}/cancel").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/resources/order", "/clubs/{clubId}/resources/{resourceId}",
                        "/clubs/{clubId}/resources/{resourceId}/maintenance").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/resources/{resourceId}",
                        "/clubs/{clubId}/resources/{resourceId}/blocks/{reservationId}",
                        "/clubs/{clubId}/resources/{resourceId}/maintenance",
                        "/clubs/{clubId}/reservations/{reservationId}/reject-reason",
                        "/clubs/{clubId}/reservations/{reservationId}/participants/me")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                // 물품 예약: 활동 회원 + 메서드의 부원 · 동아리 권한 확인
                .requestMatchers(GET, "/clubs/{clubId}/items", "/clubs/{clubId}/items/{itemId}",
                        "/clubs/{clubId}/item-reservations", "/clubs/{clubId}/item-reservations/mine",
                        "/clubs/{clubId}/item-reservations/{reservationId}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/items", "/clubs/{clubId}/items/{itemId}/reservations",
                        "/clubs/{clubId}/item-reservations/{reservationId}/return")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/items/order", "/clubs/{clubId}/items/{itemId}").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/items/{itemId}").hasAuthority(SceneAuthorities.ACTIVE)
                // 정기 예약: 활동 회원 + 메서드의 예약 승인 권한 확인
                .requestMatchers(GET, "/clubs/{clubId}/recurring-reservations").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/recurring-reservations").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/recurring-reservations/{recurrenceId}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/recurring-reservations/{recurrenceId}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                // 게시판 · 공지 · 일정 · 내 글 활동: 활동 회원 + 메서드의 부원 · 동아리 권한 확인
                .requestMatchers(GET, "/clubs/{clubId}/posts", "/clubs/{clubId}/posts/{postId}",
                        "/clubs/{clubId}/posts/{postId}/comments", "/clubs/{clubId}/schedule", "/me/posts",
                        "/clubs/{clubId}/my-comments", "/me/club-activity", "/me/liked-comments",
                        "/clubs/{clubId}/post-categories")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/clubs/{clubId}/posts", "/clubs/{clubId}/posts/{postId}/comments",
                        "/clubs/{clubId}/post-categories")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/clubs/{clubId}/board-seen", "/clubs/{clubId}/posts/{postId}", "/clubs/{clubId}/posts/{postId}/pin",
                        "/clubs/{clubId}/posts/{postId}/like", "/clubs/{clubId}/posts/{postId}/comments/{commentId}/like",
                        "/clubs/{clubId}/post-categories/order", "/clubs/{clubId}/post-categories/{categoryId}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/clubs/{clubId}/posts/{postId}", "/clubs/{clubId}/post-categories/{categoryId}",
                        "/clubs/{clubId}/posts/{postId}/pin",
                        "/clubs/{clubId}/posts/{postId}/like", "/clubs/{clubId}/posts/{postId}/comments/{commentId}",
                        "/clubs/{clubId}/posts/{postId}/comments/{commentId}/like")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                // 행사 상세: 공개 (검수 대기 · 반려는 서비스가 행사 관리자 · 서비스 관리자에게만). 공개 ID 모양만
                .requestMatchers(GET, "/events/{eventId:" + UUID_PATTERN + "}").permitAll()
                // 행사 목록 · 캘린더 · 검색 · 지난 행사 · 댓글 읽기: 공개 (공개 · 취소 행사만, 서비스가 가림)
                .requestMatchers(GET, "/events", "/events/search", "/events/past",
                        "/events/{eventId:" + UUID_PATTERN + "}/comments").permitAll()
                // 행사 좋아요 · 댓글 쓰기 · 지우기 · 댓글 좋아요: 활동 회원 (댓글 지우기는 서비스가 작성자 확인)
                .requestMatchers(POST, "/events/{eventId}/comments").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/events/{eventId}/like", "/events/{eventId}/scrap", "/events/{eventId}/applied-mark",
                        "/events/{eventId}/comments/{commentId}/like")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/events/{eventId}/like", "/events/{eventId}/scrap", "/events/{eventId}/applied-mark",
                        "/events/{eventId}/comments/{commentId}",
                        "/events/{eventId}/comments/{commentId}/like").hasAuthority(SceneAuthorities.ACTIVE)
                // 행사 만들기 · 고치기: 활동 회원 + 메서드의 행사 관리자 확인
                .requestMatchers(POST, "/events").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/events/{eventId}").hasAuthority(SceneAuthorities.ACTIVE)
                // 행사 취소 · 지우기 · 내가 연 행사 · 동아리 행사: 활동 회원 + 메서드의 행사 관리자 · 동아리 권한 확인
                .requestMatchers(POST, "/events/{eventId}/cancel").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/events/{eventId}").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(GET, "/me/events/hosted", "/me/events/managed", "/me/scraps", "/me/applied-marks",
                        "/clubs/{clubId}/events").hasAuthority(SceneAuthorities.ACTIVE)
                // 행사 신청 양식 · 신청 · 본인 취소 · 내가 신청한 행사: 활동 회원 (양식 저장은 메서드의 행사 관리자 확인)
                .requestMatchers(GET, "/events/{eventId}/application-form", "/me/applications",
                        "/events/{eventId}/applications")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/events/{eventId}/application-form").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/events/{eventId}/applications", "/events/{eventId}/applications/exports")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/events/{eventId}/applications/me").hasAuthority(SceneAuthorities.ACTIVE)
                // 행사 검수: 서비스 관리자 (메서드에도 @RequiresServiceAdmin)
                .requestMatchers(GET, "/admin/reviews", "/admin/pending-counts").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(POST, "/admin/reviews/{reviewId}/approve", "/admin/reviews/{reviewId}/reject")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                // 모은 행사 일괄 등록: 서비스 관리자 (메서드에도 @RequiresServiceAdmin)
                .requestMatchers(POST, "/admin/events/import/check", "/admin/events/import/rows",
                        "/admin/events/import/posters", "/admin/events/import/sheet/results")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(GET, "/admin/events/imports", "/admin/events/import/sheet")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(DELETE, "/admin/events/imports/{importId}").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                // 신고 접수: 활동 회원. 처리 · 정지 풀기: 서비스 관리자 (메서드에도 @RequiresServiceAdmin)
                .requestMatchers(POST, "/reports").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(GET, "/admin/reports", "/admin/reports/{reportId}")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(POST, "/admin/reports/{reportId}/resolve", "/admin/reports/{reportId}/dismiss")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(DELETE, "/admin/suspensions/{suspensionId}")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                // 서비스 공지: 읽기는 공개, 쓰기 · 고치기 · 내리기는 서비스 관리자 (메서드에도 @RequiresServiceAdmin)
                .requestMatchers(GET, "/notices", "/notices/{noticeId:" + UUID_PATTERN + "}").permitAll()
                .requestMatchers(POST, "/admin/notices").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(PUT, "/admin/notices/{noticeId}").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(DELETE, "/admin/notices/{noticeId}").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                // 소유권 복구 · 관리자 추가와 빼기 · 주간 숫자: 서비스 관리자 (메서드에도 @RequiresServiceAdmin)
                .requestMatchers(GET, "/admin/clubs/{clubId}/owner-recovery", "/admin/clubs/{clubId}/name",
                        "/admin/admins", "/admin/admins/candidate",
                        "/admin/metrics").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(POST, "/admin/clubs/{clubId}/owner-recovery", "/admin/admins")
                        .hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(PUT, "/admin/clubs/{clubId}/name").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                .requestMatchers(DELETE, "/admin/admins/{userId}").hasAuthority(SceneAuthorities.SERVICE_ADMIN)
                // 행사 조회 · 신청 링크 열기 세기: 공개 (횟수만 남긴다)
                .requestMatchers(POST, "/events/{eventId:" + UUID_PATTERN + "}/views",
                        "/events/{eventId:" + UUID_PATTERN + "}/link-opens").permitAll()
                // 차단 목록 · 차단 · 풀기: 활동 회원
                .requestMatchers(GET, "/me/blocks").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/me/blocks/{userId}").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/me/blocks/{userId}").hasAuthority(SceneAuthorities.ACTIVE)
                // 알림함 · 이 기기의 푸시 · 알림 설정: 활동 회원 (정지 · 탈퇴 대기에는 푸시가 가지 않는다)
                .requestMatchers(GET, "/me/notifications", "/me/notification-settings").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(POST, "/me/notifications/read", "/me/notifications/{notificationId}/read").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(PUT, "/me/push-device", "/me/settings", "/me/notification-settings/{category}")
                        .hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers(DELETE, "/me/push-device").hasAuthority(SceneAuthorities.ACTIVE)
                .anyRequest().denyAll();
    }
}
