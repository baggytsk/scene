package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 행사 만들기 · 상세 · 고치기 (FN-9) */
@RestController
class EventController {

    /** http · https 주소 (공백 없이) */
    static final String URL = "https?://\\S+";
    /** 한 줄 글자 (줄바꿈 같은 제어 문자 없음) */
    static final String LINE = "[^\\p{Cntrl}]*";

    private final EventService events;
    private final EventQueryService queries;

    EventController(EventService events, EventQueryService queries) {
        this.events = events;
        this.queries = queries;
    }

    /** 회원이 만들면 검수 대기, 서비스 관리자가 만들면 바로 공개 */
    @PostMapping("/events")
    ResponseEntity<EventDetail> create(SceneAuthentication user, @Valid @RequestBody NewEventRequest body) {
        EventDetail created = events.create(user, body.hostClubId(), body.event().toInput());
        return ResponseEntity.created(URI.create("/events/" + created.eventId())).body(created);
    }

    /**
     * 목록 · 캘린더: 서울 날짜 {@code [from, to)}(최대 42일)와 겹치는 공개 · 취소 행사, 시작순.
     * {@code from}이 오늘이면 끝난 행사를 빼고, 지난날이면(달력) 끝난 행사도 준다. 같은 날에는 신청 마감이 지난 행사가 뒤로 간다.
     * {@code kinds} · {@code genre} · {@code region}은 여러 번 줄 수 있다 (같은 칸끼리 '또는', 다른 칸은 '그리고').
     * 장르를 고르면 올장르 행사도 함께 준다. {@code kind}는 업데이트하지 않은 앱이 보내는 옛 형태
     */
    @GetMapping("/events")
    ResponseEntity<EventQueryService.EventList> list(@RequestParam LocalDate from, @RequestParam LocalDate to,
            @RequestParam(required = false) @Nullable List<EventKind> kinds,
            @RequestParam(name = "kind", required = false) @Nullable List<OldEventKind> oldKinds,
            @RequestParam(name = "genre", required = false) @Nullable List<Genre> genres,
            @RequestParam(name = "region", required = false) @Nullable List<Region> regions) {
        List<EventKind> all = Stream.concat(orEmpty(kinds).stream(), orEmpty(oldKinds).stream().map(OldEventKind::now))
                .distinct().toList();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(queries.list(from, to, new EventQueryService.Filter(all, orEmpty(genres), orEmpty(regions))));
    }

    private static <T> List<T> orEmpty(@Nullable List<T> values) {
        return values == null ? List.of() : values;
    }

    /**
     * 검색: 아직 안 끝난 공개 · 취소 행사, 시작순 100개까지. 띄어 쓴 낱말이 저마다 글자(제목 · 장소 · 주소 · 주최)나
     * 이름표(장르 · 형태 · 지역)에 맞아야 한다
     */
    @GetMapping("/events/search")
    ResponseEntity<EventQueryService.EventSearch> search(@RequestParam @NotBlank @Size(max = 50) String q) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(queries.search(q));
    }

    /** 끝난 공개 행사, 최근에 끝난 순 100개까지. 필터는 목록과 같다 */
    @GetMapping("/events/past")
    ResponseEntity<EventQueryService.EventSearch> past(@RequestParam(required = false) @Nullable List<EventKind> kinds,
            @RequestParam(name = "genre", required = false) @Nullable List<Genre> genres,
            @RequestParam(name = "region", required = false) @Nullable List<Region> regions) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(queries.past(new EventQueryService.Filter(orEmpty(kinds), orEmpty(genres), orEmpty(regions))));
    }

    /** 공개 행사는 누구나. 보는 사람에 따라 달라 공유 캐시에 두지 않는다 */
    @GetMapping("/events/{eventId}")
    ResponseEntity<EventDetail> detail(@Nullable SceneAuthentication user, @PathVariable UUID eventId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(queries.detail(eventId, user));
    }

    /** 통째로. {@code version}은 상세의 {@code manage.version} */
    @PutMapping("/events/{eventId}")
    EventDetail update(SceneAuthentication user, @PathVariable UUID eventId,
            @Valid @RequestBody EventEditRequest body) {
        return events.update(eventId, user, body.version(), body.event().toInput());
    }

    /** 취소: 공개된, 안 끝난 행사만. 되돌릴 수 없다 */
    @PostMapping("/events/{eventId}/cancel")
    ResponseEntity<Void> cancel(@PathVariable UUID eventId) {
        events.cancel(eventId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/{eventId}")
    ResponseEntity<Void> delete(@PathVariable UUID eventId) {
        events.delete(eventId);
        return ResponseEntity.noContent().build();
    }

    /** 내가 연 개인 행사. {@code when} 기본은 다가오는 */
    @GetMapping("/me/events/hosted")
    EventQueryService.ManagedEvents hosted(SceneAuthentication user,
            @RequestParam(defaultValue = "UPCOMING") EventQueryService.When when) {
        return queries.hosted(user, when);
    }

    /** 내가 관리하는 행사가 있는지만 (지난 · 취소 · 반려 포함). '내가 연 행사' · '동아리 행사' 줄을 보일지 */
    @GetMapping("/me/events/managed")
    EventQueryService.ManagedPresence managedPresence(SceneAuthentication user) {
        return queries.managedPresence(user.userId());
    }

    /** 내가 스크랩한 행사. {@code when} 기본은 다가오는 */
    @GetMapping("/me/scraps")
    EventQueryService.EventSearch scraps(SceneAuthentication user,
            @RequestParam(defaultValue = "UPCOMING") EventQueryService.When when) {
        return queries.scraps(user.userId(), when);
    }

    /** 앱 밖에서 신청했다고 내가 표시한 행사. 앱 신청은 {@code /me/applications} */
    @GetMapping("/me/applied-marks")
    EventQueryService.EventSearch appliedMarks(SceneAuthentication user,
            @RequestParam(defaultValue = "UPCOMING") EventQueryService.When when) {
        return queries.appliedMarks(user.userId(), when);
    }

    /** 동아리 명의 행사 (동아리 관리 권한) */
    @GetMapping("/clubs/{clubId}/events")
    EventQueryService.ManagedEvents clubEvents(@PathVariable UUID clubId,
            @RequestParam(defaultValue = "UPCOMING") EventQueryService.When when) {
        return queries.clubEvents(clubId, when);
    }

    // ── 요청 ──

    /** 만들기: 주최 동아리는 만들 때만 고른다 */
    record NewEventRequest(@Nullable UUID hostClubId, @NotNull @Valid EventBody event) {
    }

    record EventEditRequest(@NotNull Integer version, @NotNull @Valid EventBody event) {
    }

    /**
     * 행사 칸. 글자는 NFC · 앞뒤 공백 정리 뒤 검사하고 빈 문자열은 없음으로 본다.
     * 형태는 {@code kinds}로 보낸다. {@code kind}는 업데이트하지 않은 앱이 보내는 하나.
     * 시각은 분 단위 · 끝 > 시작 · 7일까지, 외부 링크 · 외부 마감은 외부 신청일 때만 (서비스가 확인)
     */
    record EventBody(@Nullable OldEventKind kind, @Nullable @Size(max = 8) List<@NotNull EventKind> kinds,
            @NotBlank @Size(max = 100) @Pattern(regexp = LINE) @CleanText String title,
            @NotNull Instant startsAt, @NotNull Instant endsAt, @NotNull Region region,
            @NotBlank @Size(max = 100) @Pattern(regexp = LINE) @CleanText String placeName,
            @NotBlank @Size(max = 200) @Pattern(regexp = LINE) @CleanText String address,
            @NotNull Boolean paid, @NotNull ApplyMethod applyMethod, @Nullable Boolean onsiteAlso,
            @Nullable @Size(max = 500) @Pattern(regexp = URL) String externalUrl,
            @Nullable @Size(max = 15) List<@NotNull Genre> genres,
            @Nullable @Size(max = 10) List<@NotNull UUID> posterIds,
            @Nullable @Size(max = 5000) @CleanText String description,
            @Nullable @Size(max = 3000) @CleanText String eligibility,
            @Nullable @Size(max = 3000) @CleanText String notes,
            @Nullable @Size(max = 300) @Pattern(regexp = URL) String instagramUrl,
            @Nullable @Size(max = 3000) @CleanText String lineup,
            @Nullable Instant externalClosesAt, @Nullable @Valid WeeklyClass weekly,
            @Nullable @Valid SourceBody source) {

        EventBody {
            title = ProfileText.clean(title);
            placeName = ProfileText.clean(placeName);
            address = ProfileText.clean(address);
            externalUrl = ProfileText.clean(externalUrl);
            description = ProfileText.clean(description);
            eligibility = ProfileText.clean(eligibility);
            notes = ProfileText.clean(notes);
            instagramUrl = ProfileText.clean(instagramUrl);
            lineup = ProfileText.clean(lineup);
        }

        EventInput toInput() {
            EventInput input = new EventInput(allKinds(), title, new EventFields(startsAt, endsAt, region, placeName, address,
                    applyMethod, Boolean.TRUE.equals(onsiteAlso), externalUrl), paid,
                    genres == null ? List.of() : genres, posterIds == null ? List.of() : posterIds,
                    description, eligibility, notes, instagramUrl, lineup, externalClosesAt, weekly, null);
            // 확인한 날이 없으면 옛날로 둔다: 고치기는 서비스가 오늘로 바꾸고, 일괄 등록은 없으면 거절한다
            return source == null ? input : input.collected(new CollectedSource(source.hostName(),
                    source.checkedOn() == null ? LocalDate.EPOCH : source.checkedOn(), source.priceNote(), source.timeKnown(),
                    source.details()));
        }

        private List<EventKind> allKinds() {
            return kinds != null && !kinds.isEmpty() ? kinds : kind == null ? List.of() : List.of(kind.now());
        }
    }

    /**
     * 모은 행사의 칸 (서비스 관리자의 일괄 등록 · 고치기). 끝이나 시작을 모르면 서버가 서울 0시로 채운다.
     * {@code checkedOn}은 일괄 등록만 보내고, 고치기는 저장한 날이 된다.
     * {@code details}는 시트에서 온 칸: 고칠 때 빠지면 지금 것을 남긴다
     */
    record SourceBody(@NotBlank @Size(max = 100) @Pattern(regexp = LINE) @CleanText String hostName,
            @Nullable LocalDate checkedOn,
            @Nullable @Size(max = 100) @Pattern(regexp = LINE) @CleanText String priceNote,
            @NotNull TimeKnown timeKnown, @Nullable @Valid CollectedDetails details) {

        SourceBody {
            hostName = ProfileText.clean(hostName);
            priceNote = ProfileText.clean(priceNote);
        }
    }
}
