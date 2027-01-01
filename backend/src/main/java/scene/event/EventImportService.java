package scene.event;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.common.time.SceneTime;

/**
 * 모은 행사 일괄 등록 (FN-32). 매주 같은 파일을 새로 만들어 다시 넣는다: 미리 보기가 새 행사 · 바뀐 행사 · 그대로를 나누고,
 * 화면이 고른 줄만 하나씩 보낸다 (한 줄이 실패해도 나머지는 들어간다).
 */
@Service
public class EventImportService {

    static final int MAX_ROWS = 200;
    /** 이보다 오래된 행사와는 견주지 않는다 */
    private static final Duration LOOK_BACK = Duration.ofDays(100);
    private static final String LOCK = "event-import";

    private final JdbcClient jdbc;
    private final EventStore store;
    private final Validator validator;
    private final Clock clock;

    EventImportService(JdbcClient jdbc, EventStore store, Validator validator, Clock clock) {
        this.jdbc = jdbc;
        this.store = store;
        this.validator = validator;
        this.clock = clock;
    }

    public enum ImportState {
        /** 새 행사 */
        NEW,
        /** 끝난 행사 (이미 있는데 내용이 다르면 {@code eventId}가 있다) */
        PAST,
        /** 이미 있고 내용이 같다 */
        SAME,
        /** 이미 있고 내용이 다르다 */
        CHANGED,
        /** 회원이 올린 같은 행사가 있다: 넣을 수 없다 */
        MEMBER,
        /** 전에 하나씩 내린 행사 (권리자의 내림 요청): 골라야만 다시 넣는다 */
        TAKEN_DOWN,
        /** 앱에서 취소한 모은 행사: 바꾸지 않는다 */
        CANCELED,
        ERROR
    }

    /**
     * @param index     보낸 줄 순서 (0부터)
     * @param version   고칠 때 보낼 판
     * @param registeredAt 이미 있는 행사가 앱에 처음 들어간 시각
     * @param hasPoster 이미 있는 행사에 포스터가 있나 (없으면 화면이 포스터만 붙일 수 있다)
     * @param posterMd5 이미 있는 행사의 포스터 원본. 없음: 붙인 적 없음 · 빈 글자: 모름. 포스터가 없는데 이 값이 있으면 앱에서 뺀 것이다
     */
    public record ImportLine(int index, ImportState state, @Nullable UUID eventId, @Nullable Integer version,
            @Nullable Instant registeredAt, boolean hasPoster, @Nullable String posterMd5,
            List<ImportChange> changes, List<ImportError> errors) {
    }

    /** 달라진 칸. 값은 저장하는 글자 그대로 (코드 · UTC 시각) */
    public record ImportChange(String field, @Nullable String before, @Nullable String after) {
    }

    public record ImportError(String field, String reason) {
    }

    public record ImportCheck(List<ImportLine> lines) {
    }

    /** 저장하지 않고 줄마다 검사한다 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ImportCheck check(List<EventController.EventBody> rows) {
        Instant now = clock.instant();
        List<List<ImportError>> errors = new ArrayList<>();
        List<@Nullable EventInput> inputs = new ArrayList<>();
        List<ImportMatcher.@Nullable Line> lines = new ArrayList<>();
        Set<List<Object>> seen = new HashSet<>();
        for (EventController.EventBody row : rows) {
            List<ImportError> found = errorsOf(row);
            EventInput input = found.isEmpty() ? row.toInput() : null;
            ImportMatcher.Line line = input == null ? null : line(input);
            if (line != null && !seen.add(List.of(line.title(), line.date()))) {
                found = List.of(new ImportError("title", "같은 이름 · 같은 날의 행사가 파일에 또 있습니다"));
                input = null;
                line = null;
            }
            errors.add(found);
            inputs.add(input);
            lines.add(line);
        }
        List<ImportMatcher.@Nullable Existing> matches = ImportMatcher.match(lines, existing(now), now);
        List<ImportLine> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            EventInput input = inputs.get(i);
            result.add(input == null ? new ImportLine(i, ImportState.ERROR, null, null, null, false, null,
                    List.of(), errors.get(i))
                    : line(i, input, matches.get(i), now));
        }
        return new ImportCheck(result);
    }

    private ImportLine line(int index, EventInput input, ImportMatcher.@Nullable Existing match, Instant now) {
        boolean past = !input.lastEndsAt().isAfter(now);
        if (match == null) {
            return new ImportLine(index, past ? ImportState.PAST : ImportState.NEW, null, null, null, false, null,
                    List.of(), List.of());
        }
        if (match.pool() != ImportMatcher.Pool.COLLECTED) {
            return new ImportLine(index, match.pool() == ImportMatcher.Pool.MEMBER ? ImportState.MEMBER
                    : ImportState.TAKEN_DOWN, null, null, null, false, null, List.of(), List.of());
        }
        EventStore.Row row = store.find(match.id());
        List<ImportChange> changes = changes(store.content(row), input);
        ImportState state = row.status() == EventStatus.CANCELED ? ImportState.CANCELED
                : changes.isEmpty() ? ImportState.SAME : past ? ImportState.PAST : ImportState.CHANGED;
        return new ImportLine(index, state, row.publicId(), row.version(), match.createdAt(),
                !store.posters(row.id()).isEmpty(), store.posterSource(row.id()), changes, List.of());
    }

    /**
     * @param takenDownOk 전에 내린 행사인 줄 알고 다시 넣는다
     * @param eventId     고칠 행사. 비우면 새로 넣는다
     * @param posterMd5   보낸 사진의 드라이브 원본. 파일로 고른 포스터면 없다
     * @param dropPoster  시트의 포스터 칸이 비어 앱의 포스터도 뺀다
     */
    record Command(UUID importId, @Nullable UUID eventId, @Nullable Integer version, boolean takenDownOk,
            @Nullable String posterMd5, boolean dropPoster, EventController.EventBody event) {
    }

    public enum ImportOutcome {
        CREATED, UPDATED, SAME
    }

    public record ImportResult(UUID eventId, ImportOutcome outcome) {
    }

    /** 한 줄 넣기 · 고치기. 잠금 하나로 차례를 세워 두 번 눌러도 한 건이다 */
    @RequiresServiceAdmin
    @Transactional
    public ImportResult apply(long userId, Command command) {
        List<ImportError> errors = errorsOf(command.event());
        if (!errors.isEmpty()) {
            throw EventService.invalid("event." + errors.getFirst().field(), errors.getFirst().reason());
        }
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))) AS locked")
                .param("key", LOCK)
                .query(Integer.class)
                .single();
        Instant now = clock.instant();
        EventInput input = command.event().toInput();
        return command.eventId() == null ? insert(userId, command, input, now) : update(userId, command, input, now);
    }

    private ImportResult insert(long userId, Command command, EventInput input, Instant now) {
        ImportMatcher.Line line = line(input);
        boolean duplicated = existing(now).stream()
                .filter(e -> e.pool() != ImportMatcher.Pool.TAKEN_DOWN || !command.takenDownOk())
                .anyMatch(e -> e.line().title().equals(line.title()) && e.line().date().equals(line.date()));
        if (duplicated) {
            throw new SceneException(ErrorCode.EVENT_IMPORT_CHANGED);
        }
        EventStore.Created created = store.insert(userId, null, EventStatus.PUBLISHED, input, now);
        jdbc.sql("UPDATE events SET import_id = :import WHERE id = :id")
                .param("import", command.importId())
                .param("id", created.id())
                .update();
        store.replaceGenres(created.id(), input.genres());
        store.replacePosters(created.id(), userId, input.posterIds(), false);
        if (!input.posterIds().isEmpty() && command.posterMd5() != null) {
            store.posterSource(created.id(), command.posterMd5());
        }
        return new ImportResult(created.publicId(), ImportOutcome.CREATED);
    }

    /**
     * 파일 값으로 덮어쓴다. 유의사항은 파일에 없으면 앱에서 적은 것을 남긴다. 포스터는 없던 행사에 붙이고, 시트에서 온
     * 포스터는 원본이 다르면 첫 장을 바꾸고 시트에서 비우면 뺀다
     */
    private ImportResult update(long userId, Command command, EventInput file, Instant now) {
        EventStore.Row row = store.lock(command.eventId()).row();
        CollectedSource source = row.source();
        if (source == null || row.status() != EventStatus.PUBLISHED) {
            throw new SceneException(ErrorCode.EVENT_IMPORT_CHANGED);
        }
        if (!Objects.equals(command.version(), row.version())) {
            throw new SceneException(ErrorCode.EVENT_STALE);
        }
        LocalDate checked = file.source().checkedOn().isAfter(source.checkedOn()) ? file.source().checkedOn()
                : source.checkedOn();
        List<UUID> posters = store.posters(row.id()).stream().map(EventStore.Poster::publicId).toList();
        String md5 = command.posterMd5();
        boolean putPoster = !file.posterIds().isEmpty()
                && (posters.isEmpty() || md5 != null && !md5.equals(store.posterSource(row.id())));
        boolean dropPoster = command.dropPoster() && file.posterIds().isEmpty() && !posters.isEmpty();
        if (changes(store.content(row), file).isEmpty() && !putPoster && !dropPoster) {
            jdbc.sql("UPDATE events SET source_checked_on = :day WHERE id = :id")
                    .param("day", checked)
                    .param("id", row.id())
                    .update();
            return new ImportResult(row.publicId(), ImportOutcome.SAME);
        }
        EventInput input = file.collected(file.source().checkedOn(checked))
                .notes(file.notes() == null ? row.notes() : file.notes());
        store.update(row.id(), input, input.fields(), EventStatus.PUBLISHED, now);
        store.replaceGenres(row.id(), input.genres());
        if (putPoster) {
            List<UUID> next = new ArrayList<>(file.posterIds());
            next.addAll(posters.stream().skip(1).toList());
            store.replacePosters(row.id(), userId, next, true);
            if (md5 != null) {
                store.posterSource(row.id(), md5);
            }
        } else if (dropPoster) {
            store.replacePosters(row.id(), userId, List.of(), true);
            store.posterSource(row.id(), null);
        }
        return new ImportResult(row.publicId(), ImportOutcome.UPDATED);
    }

    /**
     * @param total    넣은 수
     * @param reacted  남은 행사 중 댓글이나 좋아요가 붙은 수
     */
    public record ImportBatch(UUID importId, Instant createdAt, int total, int left, int reacted) {
    }

    public record ImportBatches(List<ImportBatch> items) {
    }

    /** 최근 묶음 20개. 되돌린 묶음은 묶음 번호가 지워져 나오지 않는다 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ImportBatches batches() {
        return new ImportBatches(jdbc.sql("""
                        SELECT e.import_id, min(e.created_at) AS created_at, count(*) AS total,
                               count(*) FILTER (WHERE e.deleted_at IS NULL) AS remaining,
                               count(*) FILTER (WHERE e.deleted_at IS NULL AND (
                                   EXISTS (SELECT 1 FROM event_likes l WHERE l.event_id = e.id)
                                   OR EXISTS (SELECT 1 FROM event_comments c
                                              WHERE c.event_id = e.id AND c.deleted_at IS NULL))) AS reacted
                        FROM events e WHERE e.import_id IS NOT NULL
                        GROUP BY e.import_id HAVING count(*) FILTER (WHERE e.deleted_at IS NULL) > 0
                        ORDER BY min(e.created_at) DESC LIMIT 20
                        """)
                .query((rs, n) -> new ImportBatch(rs.getObject("import_id", UUID.class), EventStore.instant(rs, "created_at"),
                        rs.getInt("total"), rs.getInt("remaining"), rs.getInt("reacted")))
                .list());
    }

    /**
     * 묶음 되돌리기: 잘못 넣은 것이라 묶음 번호를 비우고 지운다 → 다음에 새 행사로 다시 들어간다.
     * 먼저 하나씩 내린 행사는 건드리지 않아 '전에 내림'으로 남는다. 파일은 새벽 작업이 지운다 (수십 장이라 요청 안에서 지우지 않는다)
     */
    @RequiresServiceAdmin
    @Transactional
    public void undo(UUID importId) {
        Instant now = clock.instant();
        List<Long> events = jdbc.sql("""
                        SELECT id FROM events WHERE import_id = :import AND deleted_at IS NULL ORDER BY id FOR UPDATE
                        """)
                .param("import", importId)
                .query(Long.class)
                .list();
        for (long event : events) {
            jdbc.sql("UPDATE events SET import_id = NULL WHERE id = :id").param("id", event).update();
            store.delete(event, now, false);
        }
    }

    private List<ImportError> errorsOf(EventController.EventBody row) {
        List<ImportError> errors = new ArrayList<>();
        for (ConstraintViolation<EventController.EventBody> v : validator.validate(row)) {
            errors.add(new ImportError(v.getPropertyPath().toString(), v.getMessage()));
        }
        errors.sort(Comparator.comparing(ImportError::field));
        if (row.source() == null || row.source().checkedOn() == null) {
            errors.add(new ImportError("source", "주최 이름과 확인한 날이 필요합니다"));
        }
        if (row.instagramUrl() == null && row.externalUrl() == null) {
            errors.add(new ImportError("instagramUrl", "원본 주소가 없습니다"));
        }
        if (errors.isEmpty()) {
            try {
                EventService.check(row.toInput());
            } catch (SceneException e) {
                if (e.properties().get("errors") instanceof List<?> list && list.getFirst() instanceof Map<?, ?> first) {
                    errors.add(new ImportError(String.valueOf(first.get("field")), String.valueOf(first.get("reason"))));
                } else {
                    throw e;
                }
            }
        }
        return errors;
    }

    /** 앱에 공개돼 있고 아직 안 끝난 모은 행사 가운데 시트에 없는 것 */
    record Missing(UUID eventId, String title, Instant startsAt, @Nullable String judgment) {
    }

    /** 시트에 있지만 넣지 않기로 한 행 */
    record Judged(ImportMatcher.Line line, String judgment) {
    }

    /**
     * @param lines   넣을 행 (못 넣는 행은 null)
     * @param broken  변환에 걸린 행의 행사명 · 게시물: 같은 것이 있으면 빠진 행사로 보지 않는다
     * @param judged  '등록 안 함' 같은 행
     */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    List<Missing> missing(List<ImportMatcher.@Nullable Line> lines, List<ImportMatcher.Line> broken, List<Judged> judged) {
        Instant now = clock.instant();
        List<ImportMatcher.Existing> events = existing(now);
        Set<Long> found = new HashSet<>();
        ImportMatcher.match(unique(lines), events, now).stream().filter(Objects::nonNull).forEach(e -> found.add(e.id()));
        List<ImportMatcher.Existing> left = events.stream()
                .filter(e -> e.pool() == ImportMatcher.Pool.COLLECTED && e.published() && e.endsAt().isAfter(now))
                .filter(e -> !found.contains(e.id()))
                .filter(e -> broken.stream().noneMatch(b -> b.title().equals(e.line().title())
                        || b.post() != null && b.post().equals(e.line().post())))
                .toList();
        List<ImportMatcher.@Nullable Existing> matches =
                ImportMatcher.match(unique(judged.stream().map(Judged::line).toList()), left, now);
        return left.stream().map(e -> {
            int at = matches.indexOf(e);
            EventStore.Row row = store.find(e.id());
            return new Missing(e.publicId(), row.title(), e.startsAt(), at < 0 ? null : judged.get(at).judgment());
        }).toList();
    }

    /** 줄마다 앱에 있는 모은 행사 (없으면 null) */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    List<@Nullable UUID> inApp(List<ImportMatcher.@Nullable Line> lines) {
        Instant now = clock.instant();
        List<@Nullable UUID> result = new ArrayList<>();
        for (ImportMatcher.Existing match : ImportMatcher.match(unique(lines), existing(now), now)) {
            result.add(match == null || match.pool() != ImportMatcher.Pool.COLLECTED ? null : match.publicId());
        }
        return result;
    }

    /** 이 가운데 앱에 있는 모은 행사와 앱에 처음 들어간 시각 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    Map<UUID, Instant> registered(Set<UUID> events) {
        Map<UUID, Instant> result = new HashMap<>();
        if (!events.isEmpty()) {
            jdbc.sql("""
                            SELECT public_id, created_at FROM events
                            WHERE public_id IN (:ids) AND host_name IS NOT NULL AND deleted_at IS NULL
                            """)
                    .param("ids", events)
                    .query((rs, n) -> result.put(rs.getObject("public_id", UUID.class), EventStore.instant(rs, "created_at")))
                    .list();
        }
        return result;
    }

    /** 이름과 날짜가 같은 줄은 첫 줄만 ({@link #check}와 같게) */
    private static List<ImportMatcher.@Nullable Line> unique(List<? extends ImportMatcher.@Nullable Line> lines) {
        Set<List<Object>> seen = new HashSet<>();
        List<ImportMatcher.@Nullable Line> result = new ArrayList<>();
        for (ImportMatcher.Line line : lines) {
            result.add(line != null && seen.add(List.of(line.title(), line.date())) ? line : null);
        }
        return result;
    }

    static ImportMatcher.Line line(EventInput in) {
        return new ImportMatcher.Line(in.title(), SceneTime.date(in.fields().startsAt()), in.instagramUrl());
    }

    /** 견줄 행사: 살아 있는 행사(반려된 것 빼고)와 하나씩 내린 모은 행사 */
    private List<ImportMatcher.Existing> existing(Instant now) {
        return jdbc.sql("""
                        SELECT id, public_id, status, title, starts_at, last_ends_at, created_at, instagram_url, host_name IS NOT NULL AS collected,
                               deleted_at IS NOT NULL AS deleted
                        FROM events
                        WHERE last_ends_at > :since AND status <> 'REJECTED'
                          AND (deleted_at IS NULL OR import_id IS NOT NULL)
                        ORDER BY id
                        """)
                .param("since", Timestamp.from(now.minus(LOOK_BACK)))
                .query((rs, n) -> new ImportMatcher.Existing(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                        rs.getBoolean("deleted") ? ImportMatcher.Pool.TAKEN_DOWN
                                : rs.getBoolean("collected") ? ImportMatcher.Pool.COLLECTED : ImportMatcher.Pool.MEMBER,
                        rs.getString("status").equals("PUBLISHED"),
                        new ImportMatcher.Line(rs.getString("title"), SceneTime.date(EventStore.instant(rs, "starts_at")),
                                rs.getString("instagram_url")),
                        EventStore.instant(rs, "starts_at"), EventStore.instant(rs, "last_ends_at"),
                        EventStore.instant(rs, "created_at")))
                .list();
    }

    private static @Nullable String lines(@Nullable CollectedDetails details, Function<CollectedDetails, Stream<String>> of) {
        String text = details == null ? "" : of.apply(details).collect(Collectors.joining("\n"));
        return text.isEmpty() ? null : text;
    }

    private static String priceLine(CollectedDetails.CollectedPrice p) {
        CollectedDetails.CollectedSale s = p.sale();
        return s == null ? joined(p.group(), p.label(), p.amount())
                : joined(p.group(), p.label(), p.amount(), s.condition(), s.opensOn() == null ? null : s.opensOn() + "부터",
                        s.closesOn() == null ? null : s.closesOn() + "까지", s.closesAt(), s.state() == null ? null : s.state().name(),
                        s.onsite() ? "현장" : null, s.via(), s.url(), s.pickDate() ? "날짜 고르기" : null);
    }

    private static String joined(@Nullable String... parts) {
        return Stream.of(parts).filter(Objects::nonNull).collect(Collectors.joining(" "));
    }

    /** 확인한 날과 포스터는 내용으로 보지 않는다. 유의사항은 파일에 있을 때만 견준다 */
    private static List<ImportChange> changes(EventInput now, EventInput file) {
        List<ImportChange> changes = new ArrayList<>();
        EventFields a = now.fields();
        EventFields b = file.fields();
        compare(changes, "title", now.title(), file.title());
        compare(changes, "kinds", now.kinds().stream().map(Enum::name).toList(), file.kinds().stream().map(Enum::name).toList());
        compare(changes, "genres", now.genres().stream().map(Enum::name).sorted().toList(),
                file.genres().stream().map(Enum::name).sorted().toList());
        compare(changes, "startsAt", a.startsAt(), b.startsAt());
        compare(changes, "endsAt", a.endsAt(), b.endsAt());
        compare(changes, "weekly", now.weekly(), file.weekly());
        compare(changes, "timeKnown", now.source().timeKnown(), file.source().timeKnown());
        compare(changes, "region", a.region(), b.region());
        compare(changes, "placeName", a.placeName(), b.placeName());
        compare(changes, "address", a.address(), b.address());
        compare(changes, "hostName", now.source().hostName(), file.source().hostName());
        compare(changes, "paid", now.paid(), file.paid());
        CollectedDetails before = now.source().details();
        CollectedDetails after = file.source().details();
        if (after == null) {
            compare(changes, "priceNote", now.source().priceNote(), file.source().priceNote());
        } else if (!after.equals(before)) {
            // 가격 글은 가격 줄에서 만든 것이라 따로 보이지 않는다
            compare(changes, "prices", lines(before, d -> d.prices().stream().map(EventImportService::priceLine)),
                    lines(after, d -> d.prices().stream().map(EventImportService::priceLine)));
            compare(changes, "hosts", lines(before, d -> d.hosts().stream().map(h -> joined(h.name(), h.url()))),
                    lines(after, d -> d.hosts().stream().map(h -> joined(h.name(), h.url()))));
            compare(changes, "links", lines(before, d -> d.links().stream().map(l -> joined(l.label(), l.url()))),
                    lines(after, d -> d.links().stream().map(l -> joined(l.label(), l.url()))));
            compare(changes, "applyVia", lines(before, d -> d.applyVia().stream()), lines(after, d -> d.applyVia().stream()));
            compare(changes, "format", lines(before, d -> Stream.ofNullable(d.format())), lines(after, d -> Stream.ofNullable(d.format())));
            compare(changes, "viewing", before == null ? null : before.viewing(), after.viewing());
            compare(changes, "account", before == null ? null : before.account(), after.account());
            compare(changes, "area", before == null ? null : before.area(), after.area());
            compare(changes, "closesNote", before == null ? null : before.closesNote(), after.closesNote());
            compare(changes, "opensOn", before == null ? null : before.opensOn(), after.opensOn());
            compare(changes, "earlyBirdOn", before == null ? null : before.earlyBirdOn(), after.earlyBirdOn());
            compare(changes, "contact", before == null ? null : before.contact(), after.contact());
            CollectedDetails.CollectedPage old = before == null ? null : before.page();
            CollectedDetails.CollectedPage page = after.page();
            compare(changes, "mainKind", old == null ? null : old.mainKind(), page == null ? null : page.mainKind());
            compare(changes, "dates", old == null ? null : old.dates(), page == null ? null : page.dates());
            compare(changes, "entry", old == null ? null : old.entry(), page == null ? null : page.entry());
            compare(changes, "placeNote", old == null ? null : old.placeNote(), page == null ? null : page.placeNote());
            compare(changes, "qualify", old == null ? null : old.qualify(), page == null ? null : page.qualify());
            if (changes.isEmpty() && Objects.equals(now.description(), file.description())) {
                // 글은 같고 나눠 둔 모양만 다르다: 바뀐 것이 없다고 하면 반영되지 않는다
                changes.add(new ImportChange("page", null, null));
            }
        }
        compare(changes, "applyMethod", a.applyMethod(), b.applyMethod());
        compare(changes, "externalUrl", a.externalUrl(), b.externalUrl());
        compare(changes, "externalClosesAt", now.externalClosesAt(), file.externalClosesAt());
        compare(changes, "onsiteAlso", a.onsiteAlso(), b.onsiteAlso());
        compare(changes, "instagramUrl", now.instagramUrl(), file.instagramUrl());
        compare(changes, "description", now.description(), file.description());
        compare(changes, "lineup", now.lineup(), file.lineup());
        compare(changes, "eligibility", now.eligibility(), file.eligibility());
        if (file.notes() != null) {
            compare(changes, "notes", now.notes(), file.notes());
        }
        return changes;
    }

    private static void compare(List<ImportChange> changes, String field, @Nullable Object before,
            @Nullable Object after) {
        if (!Objects.equals(before, after)) {
            changes.add(new ImportChange(field, text(before), text(after)));
        }
    }

    private static @Nullable String text(@Nullable Object value) {
        return value instanceof List<?> list ? String.join(",", list.stream().map(String::valueOf).toList())
                : value instanceof WeeklyClass weekly ? weekly.codes() + (weekly.until() == null ? "" : "/" + weekly.until())
                : value == null ? null : value.toString();
    }
}
