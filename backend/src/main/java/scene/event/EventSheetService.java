package scene.event;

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
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;

/**
 * 행사 시트 자동 반영 (FN-32): 시트를 등록 파일과 같은 모양으로 읽고, 포스터를 가져오고, 결과를 시트에 적는다.
 * 검사와 넣기는 {@link EventImportService}가 한다. 구글을 부르는 동안 DB 트랜잭션을 열지 않는다.
 */
@Service
public class EventSheetService {

    private final EventSheet sheet;
    private final GoogleClient google;
    private final EventImportService imports;
    private final PhotoService photos;
    /** 포스터는 서버 전체에서 한 장씩 (메모리) */
    private final Semaphore downloading = new Semaphore(1);

    EventSheetService(EventSheet sheet, GoogleClient google, EventImportService imports, PhotoService photos) {
        this.sheet = sheet;
        this.google = google;
        this.imports = imports;
        this.photos = photos;
    }

    /**
     * @param row     시트의 행 번호
     * @param done    등록 판단이 이미 올린 행사 ('등록 완료' · '최신화 필요')
     * @param stale   등록 판단이 '최신화 필요'
     * @param written 등록 완료와 등록 일시가 모두 적혀 있다
     * @param poster  '포스터' 칸의 파일 이름
     * @param files   폴더에서 그 이름인 파일. 여럿이면 최근 것부터
     * @param look    사람이 한 번 볼 것
     */
    public record SheetEvent(int row, boolean done, boolean stale, boolean written, @Nullable String poster, List<SheetPoster> files,
            List<String> look, EventController.EventBody event) {
    }

    public record SheetPoster(String fileId, String md5, long size, Instant modifiedAt) {
    }

    /** 바꿀 수 없어 넣지 못하는 행 */
    public record SheetRejected(int row, String title, @Nullable LocalDate date, String reason) {
    }

    /** @param judgment 시트의 지금 등록 판단. 없으면 시트에 그 행사가 없다 */
    public record SheetMissing(UUID eventId, String title, Instant startsAt, @Nullable String judgment) {
    }

    public record SheetImport(List<SheetEvent> events, List<SheetRejected> rejected, List<SheetMissing> missing) {
    }

    @RequiresServiceAdmin
    public SheetImport load() {
        EventSheet.Read read = sheet.read();
        List<EventSheet.Row> rows = read.rows();
        List<EventSheet.Row> targets = rows.stream().filter(EventSheet.Row::target).toList();
        if (targets.isEmpty()) {
            throw new SceneException(ErrorCode.EVENT_SHEET_EMPTY);
        }
        if (targets.size() > EventImportService.MAX_ROWS) {
            throw new SceneException(ErrorCode.EVENT_SHEET_TOO_MANY);
        }
        Map<String, List<GoogleClient.DriveFile>> files = google.posterFiles().stream()
                .sorted(Comparator.comparing(GoogleClient.DriveFile::modifiedAt).reversed())
                .collect(Collectors.groupingBy(f -> SheetEventConverter.clean(f.name())));

        List<SheetEvent> events = new ArrayList<>();
        List<SheetRejected> rejected = new ArrayList<>();
        List<ImportMatcher.@Nullable Line> lines = new ArrayList<>();
        List<ImportMatcher.Line> broken = new ArrayList<>();
        for (EventSheet.Row row : targets) {
            SheetEventConverter.Converted converted = SheetEventConverter.convert(row);
            LocalDate date = SheetEventConverter.date(row);
            if (converted.event() == null) {
                rejected.add(new SheetRejected(row.number(), row.title(), date, String.join(", ", converted.problems())));
                broken.add(line(row, date));
                continue;
            }
            String poster = row.text(EventSheet.POSTER);
            events.add(new SheetEvent(row.number(), row.stale() || row.text(EventSheet.JUDGMENT).equals(EventSheet.DONE), row.stale(), row.written(),
                    poster.isEmpty() ? null : poster,
                    files.getOrDefault(poster, List.of()).stream()
                            .map(f -> new SheetPoster(f.id(), f.md5(), f.size(), f.modifiedAt())).toList(),
                    converted.look(), converted.event()));
            lines.add(line(row, date));
        }
        read.strays().forEach(p -> rejected.add(new SheetRejected(p.number(), "가격 탭, " + p.text(EventSheet.PRICE_NAME), null,
                "행사 탭에 없는 행사 ID: " + p.text(0))));
        List<EventImportService.Judged> judged = rows.stream().filter(r -> !r.target())
                .filter(r -> SheetEventConverter.date(r) != null)
                .map(r -> new EventImportService.Judged(line(r, SheetEventConverter.date(r)), r.text(EventSheet.JUDGMENT)))
                .toList();
        List<SheetMissing> missing = imports.missing(lines, broken, judged).stream()
                .map(m -> new SheetMissing(m.eventId(), m.title(), m.startsAt(), m.judgment())).toList();
        return new SheetImport(events, rejected, missing);
    }

    private static ImportMatcher.Line line(EventSheet.Row row, @Nullable LocalDate date) {
        return new ImportMatcher.Line(row.title(), date == null ? LocalDate.EPOCH : date, row.link(EventSheet.TITLE));
    }

    /** @param md5 방금 받은 파일의 원본 (목록을 본 뒤 바뀌었을 수 있다) */
    public record UploadedPoster(UUID photoId, String md5) {
    }

    /** 드라이브의 포스터 한 장을 사진으로 */
    @RequiresServiceAdmin
    public UploadedPoster poster(long userId, String fileId) {
        if (!downloading.tryAcquire()) {
            throw new SceneException(ErrorCode.TOO_MANY_REQUESTS);
        }
        try {
            GoogleClient.Download poster = google.poster(fileId);
            return new UploadedPoster(photos.upload(userId, PhotoPurpose.EVENT, poster.content()), poster.file().md5());
        } finally {
            downloading.release();
        }
    }

    /**
     * 이번에 다룬 행사 하나.
     *
     * @param event  앱의 행사 (없으면 앱에 없다)
     * @param reason 못 넣은 이유. 비면 앱에 있는 행사다
     * @param reflected 이번에 새로 넣었거나 바뀐 내용을 반영했다
     */
    record Handled(String title, @Nullable LocalDate date, @Nullable UUID event, @Nullable String reason, boolean reflected) {
    }

    public enum SkipReason {
        /** 그사이 이름이나 날짜가 바뀌었거나 지워졌다 */
        NOT_FOUND,
        /** 그사이 등록 판단을 사람이 바꿨다 */
        JUDGMENT_CHANGED,
        /** 앱에 없는 행사 */
        NOT_IN_APP,
        /** 메모 칸에 식 · 링크 · 서식이 있어 이유를 적지 않았다 */
        MEMO_KEPT
    }

    public record Skipped(String title, SkipReason why, @Nullable String reason) {
    }

    /**
     * @param written   고친 행 수
     * @param misplaced 그사이 줄이 밀려 다른 행사에 적혔을 수 있는 행 번호
     */
    public record SheetResult(int written, List<Skipped> skipped, List<Integer> misplaced) {
    }

    /** 앱에 있는지를 기준으로 시트에 적는다. 다시 불러도 안 적힌 것만 적는다 */
    @RequiresServiceAdmin
    public SheetResult write(List<Handled> handled) {
        EventSheet.Snapshot now = sheet.readToWrite();
        List<EventSheet.Row> rows = now.rows();
        List<@Nullable UUID> inApp = imports.inApp(rows.stream()
                .map(r -> r.target() && SheetEventConverter.convert(r).event() != null
                        ? line(r, SheetEventConverter.date(r)) : null)
                .collect(Collectors.toCollection(ArrayList::new)));
        Map<UUID, EventSheet.Row> rowOf = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            if (inApp.get(i) != null) {
                rowOf.put(inApp.get(i), rows.get(i));
            }
        }
        Map<UUID, Instant> registered = imports.registered(handled.stream().map(Handled::event)
                .filter(Objects::nonNull).collect(Collectors.toSet()));

        EventSheet.Changes changes = new EventSheet.Changes(now);
        List<Skipped> skipped = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        // 앱에 있는 행사부터 제 줄을 찾는다: 이름과 날짜가 같은 두 줄이 있어도 섞이지 않게
        List<Handled> ordered = handled.stream()
                .sorted(Comparator.comparing(h -> h.event() == null || !rowOf.containsKey(h.event()))).toList();
        for (Handled h : ordered) {
            EventSheet.Row row = h.event() == null ? null : rowOf.get(h.event());
            if (row == null) {
                row = only(rows, h, used);
            }
            if (row == null || !used.add(row.number())) {
                skipped.add(new Skipped(h.title(), SkipReason.NOT_FOUND, h.reason()));
            } else if (h.reason() != null && row.text(EventSheet.JUDGMENT).equals(EventSheet.WAITING)) {
                // 같은 화면에서 다시 적을 때: 앞에서 이미 판단 대기로 돌렸다
                continue;
            } else if (!row.target()) {
                skipped.add(new Skipped(h.title(), SkipReason.JUDGMENT_CHANGED, h.reason()));
            } else if (h.reason() != null) {
                if (unusable(row)) {
                    changes.waiting(row);
                }
                if (!changes.failed(row, h.reason())) {
                    skipped.add(new Skipped(h.title(), SkipReason.MEMO_KEPT, h.reason()));
                }
            } else if (!registered.containsKey(h.event())) {
                skipped.add(new Skipped(h.title(), SkipReason.NOT_IN_APP, null));
            } else if (row.stale() && !h.reflected()) {
                // 시트를 아직 안 고쳤거나 반영하지 않았다: 표시를 지우지 않는다
                continue;
            } else if (!changes.registered(row, registered.get(h.event()))) {
                skipped.add(new Skipped(h.title(), SkipReason.MEMO_KEPT, null));
            }
        }
        return new SheetResult(changes.rowCount(), skipped, sheet.write(changes));
    }

    /** 지금 시트의 내용으로는 넣을 수 없다. 잠깐의 오류로 못 넣은 행사는 아니다 */
    private boolean unusable(EventSheet.Row row) {
        EventController.EventBody event = SheetEventConverter.convert(row).event();
        return event == null || imports.check(List.of(event)).lines().getFirst().state() == EventImportService.ImportState.ERROR;
    }

    /** 이름과 날짜가 같은 줄이 하나뿐일 때만 */
    private static EventSheet.@Nullable Row only(List<EventSheet.Row> rows, Handled h, Set<Integer> used) {
        List<EventSheet.Row> found = rows.stream()
                .filter(r -> !used.contains(r.number()))
                .filter(r -> ImportMatcher.title(r.title()).equals(ImportMatcher.title(SheetEventConverter.clean(h.title()))))
                .filter(r -> h.date() == null || h.date().equals(SheetEventConverter.date(r)))
                .toList();
        return found.size() == 1 ? found.getFirst() : null;
    }
}
