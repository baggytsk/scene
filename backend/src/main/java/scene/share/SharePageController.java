package scene.share;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.servlet.ModelAndView;
import scene.auth.AuthProperties;
import scene.club.ClubPreview;
import scene.club.ClubQueryService;
import scene.club.JoinPolicy;
import scene.common.code.Genre;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.web.ShareLinks;
import scene.common.web.ShareProperties;
import scene.event.ApplicationView;
import scene.event.ApplyMethod;
import scene.event.CollectedDetails;
import scene.event.EventDetail;
import scene.event.EventKind;
import scene.event.EventQueryService;
import scene.event.EventStatus;
import scene.photo.PhotoProperties;

/**
 * 행사 · 동아리 공유 페이지 (FN-30 · FN-63). 미리보기 봇은 자바스크립트를 실행하지 않으므로 OG 태그가 든 HTML을
 * 서버가 그린다 (ADR-005). 보기 전용이고 행동은 앱 · 웹 앱에서 한다.
 *
 * <p>비로그인 시선으로 읽는다(Access 토큰을 읽지 않는 경로). 검수 대기 · 반려 · 지운 행사, 지운 동아리, 없는 ID는
 * 모두 같은 '볼 수 없는 내용' 404 — 없음과 비공개를 구별하지 않는다.
 */
@Controller
class SharePageController {

    static final int INTRO_MAX = 300;
    static final int OG_DESCRIPTION_MAX = 100;
    static final int CLUB_EVENTS = 3;
    /** 웹 탐색의 클래스 탭에 나오는 형태 */
    private static final Set<EventKind> LESSONS = EnumSet.of(EventKind.CLASS, EventKind.WORKSHOP);
    /** 앱의 CONTACT_EMAIL과 같은 주소 */
    static final String CONTACT = "we@thescene.co.kr";
    /** 취소 표시가 5분 안에 반영되게. 카톡 말풍선 카드는 카카오가 따로 캐시한다 */
    static final String CACHE = "public, max-age=300";

    private static final String COPY_SCRIPT_HASH = cspHash(SharePage.COPY_SCRIPT);
    /** 자체 브라우저로 링크를 여는 앱: User-Agent에 든 글자와 이름 */
    private static final Map<String, String> IN_APP = Map.of("KAKAOTALK", "카카오톡", "Instagram", "인스타그램",
            "FBAN/", "페이스북", "FBAV/", "페이스북", "NAVER(inapp", "네이버", " Line/", "라인");

    private final EventQueryService events;
    private final ClubQueryService clubs;
    private final ShareLinks links;
    private final ShareProperties share;
    private final @Nullable String webUrl;
    private final String imageOrigin;
    private final Clock clock;

    SharePageController(EventQueryService events, ClubQueryService clubs, ShareLinks links, ShareProperties share,
            AuthProperties auth, PhotoProperties photos, Clock clock) {
        this.events = events;
        this.clubs = clubs;
        this.links = links;
        this.share = share;
        this.webUrl = auth.webUrl() == null || auth.webUrl().isBlank() ? null : auth.webUrl();
        this.imageOrigin = origin(photos.cdnUrl());
        this.clock = clock;
    }

    @GetMapping(ShareLinks.EVENT_PATH + "{id}")
    ModelAndView event(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) {
        UUID eventId = uuid(id);
        if (eventId == null) {
            return notFound(response);
        }
        EventDetail e;
        try {
            e = events.detail(eventId, null);
        } catch (SceneException ex) {
            return notFound(ex, ErrorCode.EVENT_NOT_FOUND, response);
        }
        boolean canceled = e.status() == EventStatus.CANCELED;
        boolean ended = !canceled && !e.lastEndsAt().isAfter(clock.instant());
        ApplicationView.EventApply apply = e.apply();
        boolean open = !canceled && !ended && (e.applyMethod() == ApplyMethod.EXTERNAL ? externalOpen(e)
                : apply != null && apply.state() == ApplicationView.ApplyState.OPEN);
        boolean lesson = LESSONS.containsAll(e.kinds());
        SharePage.@Nullable Link more = link(lesson ? "다른 클래스 보기" : "다른 행사 보기",
                webUrl == null ? null : webUrl + (lesson ? "/events?tab=class" : "/events"));
        String when = ShareLabels.startsAt(e);
        String url = pageUrl(links.event(e.eventId()), request);
        String web = webUrl == null ? null : webUrl + "/events/" + e.eventId();
        List<String> posters = e.posters().stream().map(p -> absolute(p.url())).filter(p -> p != null).toList();
        SharePage.Meta meta = new SharePage.Meta(e.title() + " · SCENE",
                canceled ? "[취소] " + e.title() : e.title(),
                ShareLabels.cut(when + ", " + e.placeName(), OG_DESCRIPTION_MAX), posters.isEmpty() ? null : posters.getFirst(),
                url, openApp("e", e.eventId(), web, request), webUrl,
                canceled || ended ? more : link(open ? "웹에서 신청하기" : "웹에서 보기", web), null,
                links(canceled || ended ? link("웹에서 계속 보기", web) : more), share.appStoreUrl(), share.playStoreUrl(),
                inApp(url, request));
        SharePage.Event page = new SharePage.Event(meta, e.title(), when, e.placeName() + ", " + e.address(),
                ShareLabels.kinds(e.kinds()), e.genres().stream().map(ShareLabels::genre).toList(), host(e.host()),
                price(e, apply), canceled || ended ? null : e.applyMethod() == ApplyMethod.EXTERNAL ? externalLine(e) : applyLine(apply),
                ShareLabels.cut(e.description(), INTRO_MAX),
                posters, canceled, ended, source(e));
        headers(response, CACHE);
        return new ModelAndView("share/event", "page", page);
    }

    @GetMapping(ShareLinks.CLUB_PATH + "{id}")
    ModelAndView club(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) {
        UUID clubId = uuid(id);
        if (clubId == null) {
            return notFound(response);
        }
        ClubPreview c;
        try {
            c = clubs.preview(clubId, null);
        } catch (SceneException ex) {
            return notFound(ex, ErrorCode.CLUB_NOT_FOUND, response);
        }
        String line = String.join(", ", c.school() == null
                ? List.of(ShareLabels.region(c.region()), ShareLabels.type(c.type()))
                : List.of(ShareLabels.region(c.region()), c.school().name(), ShareLabels.type(c.type())));
        List<String> genres = c.allGenres() ? List.of(ShareLabels.genre(Genre.ALL))
                : c.genres().stream().map(ShareLabels::genre).toList();
        String url = pageUrl(links.club(c.clubId()), request);
        String web = webUrl == null ? null : webUrl + "/clubs/" + c.clubId();
        String cover = c.coverPhoto() == null ? null : absolute(c.coverPhoto().url());
        List<SharePage.ClubEvent> upcoming = events.clubUpcoming(c.clubId(), CLUB_EVENTS).stream()
                .map(ev -> new SharePage.ClubEvent(ev.title(), ShareLabels.day(ev.startsAt()),
                        pageUrl(links.event(ev.eventId()), ShareLinks.EVENT_PATH + ev.eventId())))
                .toList();
        SharePage.Meta meta = new SharePage.Meta(c.name() + " · SCENE", c.name(),
                ShareLabels.cut(genres.isEmpty() ? line : line + ", " + String.join(", ", genres), OG_DESCRIPTION_MAX),
                cover, url, openApp("c", c.clubId(), web, request), webUrl,
                c.recruiting() ? link(c.joinPolicy() == JoinPolicy.AUTO ? "웹에서 바로 가입하기" : "웹에서 가입 신청하기", web) : null,
                c.recruiting() ? null : "모집하지 않아요",
                c.recruiting() ? List.of() : links(link("다른 동아리 보기", webUrl == null ? null : webUrl + "/clubs"),
                        link("웹에서 계속 보기", web)), share.appStoreUrl(), share.playStoreUrl(),
                inApp(url, request));
        SharePage.Club page = new SharePage.Club(meta, c.name(), line, genres, c.recruiting(),
                ShareLabels.cut(c.intro(), INTRO_MAX), cover, upcoming);
        headers(response, CACHE);
        return new ModelAndView("share/club", "page", page);
    }

    private ModelAndView notFound(SceneException ex, ErrorCode expected, HttpServletResponse response) {
        if (ex.errorCode() != expected) {
            throw ex;
        }
        return notFound(response);
    }

    private ModelAndView notFound(HttpServletResponse response) {
        headers(response, "no-cache");
        ModelAndView view = new ModelAndView("share/not-found", "web", webUrl);
        view.setStatus(HttpStatus.NOT_FOUND);
        return view;
    }

    private void headers(HttpServletResponse response, String cache) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, cache);
        // '앱에서 보기'가 기기(iOS · Android)에 따라 다르다
        response.setHeader(HttpHeaders.VARY, HttpHeaders.USER_AGENT);
        response.setHeader("Content-Security-Policy", "default-src 'none'; img-src " + imageOrigin
                // 탭 아이콘은 웹 앱의 파일을 쓴다
                + (webUrl == null ? "" : " " + origin(webUrl)) + "; script-src " + COPY_SCRIPT_HASH + "; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    }

    /**
     * '앱에서 보기'. 카톡 안 브라우저에서는 유니버설 링크가 잘 걸리지 않아 이 버튼이 앱으로 가는 주된 길이다.
     * iOS = 앱 주소(같은 도메인 안 이동은 유니버설 링크가 걸리지 않으므로). Android = intent 주소 + 앱이 없을 때 갈 곳
     * (Play 주소, 없으면 웹, 그것도 없으면 이 페이지)
     */
    private String openApp(String kind, UUID id, @Nullable String web, HttpServletRequest request) {
        String path = kind + "/" + id;
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent == null || !agent.contains("Android")) {
            return share.appScheme() + "://" + path;
        }
        String fallback = share.playStoreUrl() != null ? share.playStoreUrl()
                : web != null ? web : request.getRequestURL().toString();
        return "intent://" + path + "#Intent;scheme=" + share.appScheme() + ";package=" + share.androidPackage()
                + ";S.browser_fallback_url=" + URLEncoder.encode(fallback, StandardCharsets.UTF_8) + ";end";
    }

    /** 앱 안 브라우저에서는 앱 열기나 로그인이 막힐 때가 있어 기본 브라우저로 여는 길을 알린다 */
    static SharePage.@Nullable InApp inApp(String url, HttpServletRequest request) {
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent == null) {
            return null;
        }
        return IN_APP.entrySet().stream().filter(app -> agent.contains(app.getKey())).findFirst()
                .map(app -> new SharePage.InApp(app.getValue(), app.getKey().equals("KAKAOTALK")
                        ? "kakaotalk://web/openExternal?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8) : null))
                .orElse(null);
    }

    private static String pageUrl(@Nullable String link, HttpServletRequest request) {
        return link != null ? link : request.getRequestURL().toString();
    }

    private static String pageUrl(@Nullable String link, String path) {
        return link != null ? link : path;
    }

    private static String host(EventDetail.Host host) {
        if (host.club() != null) {
            return host.club().name();
        }
        return host.nickname() != null ? host.nickname() : "(탈퇴한 회원)";
    }

    private static String price(EventDetail e, ApplicationView.@Nullable EventApply apply) {
        if (apply != null && !apply.tickets().isEmpty()) {
            return String.join(", ", apply.tickets().stream()
                    .map(t -> t.name() + " " + ShareLabels.won(t.price())).toList());
        }
        if (e.source() != null && e.source().priceNote() != null) {
            return e.source().priceNote();
        }
        return e.paid() ? "유료" : "무료";
    }

    private static SharePage.@Nullable Source source(EventDetail e) {
        if (e.source() == null) {
            return null;
        }
        return new SharePage.Source(absolute(e.source().url()),
                e.instagramUrl() != null ? "인스타그램 원본 보기" : "원본 보기",
                e.source().checkedOn().getMonthValue() + "월 " + e.source().checkedOn().getDayOfMonth() + "일",
                CONTACT);
    }

    private static @Nullable String applyLine(ApplicationView.@Nullable EventApply apply) {
        if (apply == null) {
            return null;
        }
        return switch (apply.state()) {
            case OPEN -> apply.closesAt() == null ? "앱에서 신청" : "신청 마감 " + ShareLabels.dayTime(apply.closesAt());
            case FULL -> "정원이 찼어요";
            case CLOSED -> "신청을 마감했어요";
            case PREPARING -> null;
        };
    }

    /** 외부 신청을 받는 중인지. 마감을 모르면 받는 중으로 본다 */
    private boolean externalOpen(EventDetail e) {
        CollectedDetails details = e.source() == null ? null : e.source().details();
        return (details == null || !details.closed())
                && (e.externalClosesAt() == null || e.externalClosesAt().isAfter(clock.instant()));
    }

    private static SharePage.@Nullable Link link(String label, @Nullable String url) {
        return url == null ? null : new SharePage.Link(label, url);
    }

    private static List<SharePage.Link> links(SharePage.@Nullable Link... links) {
        return Arrays.stream(links).filter(Objects::nonNull).toList();
    }

    /** 외부 신청: 마감을 모르면 줄을 넣지 않는다 */
    private @Nullable String externalLine(EventDetail e) {
        CollectedDetails details = e.source() == null ? null : e.source().details();
        boolean closed = details != null && details.closed();
        if (e.externalClosesAt() == null && !closed) {
            return details == null ? null : details.closesNote();
        }
        if (externalOpen(e)) {
            return "신청 마감 " + ShareLabels.dayTime(e.externalClosesAt());
        }
        return e.onsiteAlso() ? "사전 예매 종료, 현장 접수만 가능해요" : "사전 예매 종료";
    }

    private static @Nullable String absolute(@Nullable String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://")) ? url : null;
    }

    private static @Nullable UUID uuid(String value) {
        try {
            return value.length() == 36 ? UUID.fromString(value) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cspHash(String script) {
        try {
            return "'sha256-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(script.getBytes(StandardCharsets.UTF_8))) + "'";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** CSP 그림 출처: 사진 주소의 origin. 없으면 그림을 막는다 */
    private static String origin(@Nullable String cdnUrl) {
        if (cdnUrl == null || cdnUrl.isBlank()) {
            return "'none'";
        }
        URI uri = URI.create(cdnUrl.trim());
        if (uri.getScheme() == null || uri.getHost() == null) {
            return "'none'";
        }
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }
}
