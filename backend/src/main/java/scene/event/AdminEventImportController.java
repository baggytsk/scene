package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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

    AdminEventImportController(EventImportService imports) {
        this.imports = imports;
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
                body.version(), Boolean.TRUE.equals(body.takenDownOk()), body.event()));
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

    /** @param importId 화면이 파일을 열 때 만든 묶음 번호 */
    record ImportRowRequest(@NotNull UUID importId, @Nullable UUID eventId, @Nullable Integer version,
            @Nullable Boolean takenDownOk, @NotNull EventController.EventBody event) {
    }
}
