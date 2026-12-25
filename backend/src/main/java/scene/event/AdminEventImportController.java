package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

/** 모은 행사 일괄 등록 (FN-32). 경로 규칙 {@code /admin/**}과 서비스 메서드 검사 둘 다 */
@RestController
class AdminEventImportController {

    private final EventImportService imports;
    private final EventSheetService sheets;

    AdminEventImportController(EventImportService imports, EventSheetService sheets) {
        this.imports = imports;
        this.sheets = sheets;
    }

    /** 구글 시트를 등록 파일과 같은 모양으로 읽는다. 저장하지 않는다 */
    @GetMapping("/admin/events/import/sheet")
    EventSheetService.SheetImport sheet() {
        return sheets.load();
    }

    /** 드라이브의 포스터 한 장을 사진으로. 받은 사진 ID를 한 줄 넣기에 쓴다 */
    @PostMapping("/admin/events/import/posters")
    EventSheetService.UploadedPoster poster(SceneAuthentication user, @Valid @RequestBody SheetPosterRequest body) {
        return sheets.poster(user.userId(), body.fileId());
    }

    /** 시트에 등록 완료 · 등록 일시 · 실패 이유를 적는다 */
    @PostMapping("/admin/events/import/sheet/results")
    EventSheetService.SheetResult results(@Valid @RequestBody SheetResultsRequest body) {
        return sheets.write(body.events().stream()
                .map(e -> new EventSheetService.Handled(e.title(), e.date(), e.eventId(), e.reason(), Boolean.TRUE.equals(e.reflected()))).toList());
    }

    /** 저장하지 않고 줄마다 검사한다. 줄의 잘못은 400이 아니라 그 줄의 {@code errors}로 */
    @PostMapping("/admin/events/import/check")
    EventImportService.ImportCheck check(@Valid @RequestBody ImportCheckRequest body) {
        return imports.check(body.events());
    }

    /** 한 줄 넣기({@code eventId} 없음) · 고치기. 미리 본 뒤 달라졌으면 409 */
    @PostMapping("/admin/events/import/rows")
    EventImportService.ImportResult apply(SceneAuthentication user, @Valid @RequestBody ImportRowRequest body) {
        return imports.apply(user.userId(), new EventImportService.Command(body.importId(), body.eventId(),
                body.version(), Boolean.TRUE.equals(body.takenDownOk()), body.posterMd5(), Boolean.TRUE.equals(body.dropPoster()), body.event()));
    }

    @GetMapping("/admin/events/imports")
    EventImportService.ImportBatches batches() {
        return imports.batches();
    }

    /** 묶음 되돌리기 */
    @DeleteMapping("/admin/events/imports/{importId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undo(@PathVariable UUID importId) {
        imports.undo(importId);
    }

    /** 줄 안은 {@code @Valid}를 달지 않는다: 한 줄이 틀려도 나머지를 검사한다 */
    record ImportCheckRequest(@NotNull @Size(min = 1, max = EventImportService.MAX_ROWS)
            List<EventController.@NotNull EventBody> events) {
    }

    /**
     * @param importId  화면이 파일이나 시트를 열 때 만든 묶음 번호
     * @param posterMd5 보낸 사진의 드라이브 원본
     * @param dropPoster 시트의 포스터 칸이 비어 앱의 포스터도 뺀다
     */
    record ImportRowRequest(@NotNull UUID importId, @Nullable UUID eventId, @Nullable Integer version,
            @Nullable Boolean takenDownOk, @Nullable @Pattern(regexp = "[0-9a-f]{32}") String posterMd5,
            @Nullable Boolean dropPoster, @NotNull EventController.EventBody event) {
    }

    record SheetPosterRequest(@NotNull @Pattern(regexp = "[\\w-]{1,200}") String fileId) {
    }

    record SheetResultsRequest(@NotNull @Size(min = 1, max = EventImportService.MAX_ROWS)
            List<@NotNull @Valid SheetResultRow> events) {
    }

    /**
     * @param reason    못 넣은 이유. 비면 앱에 있는 행사
     * @param reflected 이번에 새로 넣었거나 바뀐 내용을 반영했다. 참일 때만 최신화 필요를 등록 완료로 바꾼다
     */
    record SheetResultRow(@NotNull @Size(max = 500) String title, @Nullable LocalDate date, @Nullable UUID eventId,
            @Nullable @Size(max = 1000) String reason, @Nullable Boolean reflected) {
    }
}
