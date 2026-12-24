package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;
import scene.user.RealName;

/** 행사 신청 양식 · 신청 · 본인 취소 · 명단 · 내보내기 · 내가 신청한 행사 (FN-10 · FN-49) */
@RestController
class EventApplicationController {

    private final EventApplicationFormService forms;
    private final EventApplicationService applications;
    private final EventRosterService rosters;

    EventApplicationController(EventApplicationFormService forms, EventApplicationService applications,
            EventRosterService rosters) {
        this.forms = forms;
        this.applications = applications;
        this.rosters = rosters;
    }

    /** 로그인 회원: 공개 행사. 행사 관리자는 검수 중 행사도 (양식이 없으면 빈 양식) */
    @GetMapping("/events/{eventId}/application-form")
    ResponseEntity<ApplicationView.ApplicationFormView> form(SceneAuthentication user, @PathVariable UUID eventId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(forms.form(eventId, user));
    }

    /** 행사 관리자: 통째로. {@code version}은 행사 상세 {@code manage.version} (저장하면 오른다) */
    @PutMapping("/events/{eventId}/application-form")
    ApplicationView.ApplicationFormView saveForm(SceneAuthentication user, @PathVariable UUID eventId,
            @Valid @RequestBody FormRequest body) {
        return forms.save(eventId, user, body.version(), body.toInput());
    }

    @PostMapping("/events/{eventId}/applications")
    ResponseEntity<ApplicationView.ApplicationCreated> apply(SceneAuthentication user, @PathVariable UUID eventId,
            @Valid @RequestBody EventApplyRequest body) {
        ApplicationView.ApplicationCreated applied = applications.apply(eventId, user.userId(), body.toInput());
        return ResponseEntity.created(URI.create("/events/" + eventId + "/applications/me")).body(applied);
    }

    /** 본인 취소: 신청 중 · 마감 전만 */
    @DeleteMapping("/events/{eventId}/applications/me")
    ResponseEntity<Void> cancel(SceneAuthentication user, @PathVariable UUID eventId) {
        applications.cancel(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    /** 행사 관리자: 명단 (취소 포함, 신청 순). 끝나고 30일 지나면 개인 정보가 빠진다 */
    @GetMapping("/events/{eventId}/applications")
    ResponseEntity<EventRosterService.EventRoster> roster(@PathVariable UUID eventId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(rosters.roster(eventId));
    }

    /** 행사 관리자: 명단 CSV. 기록이 남는 일이라 POST (미리 불러오기 · 재시도로 기록이 겹치지 않게) */
    @PostMapping("/events/{eventId}/applications/exports")
    ResponseEntity<byte[]> export(SceneAuthentication user, @PathVariable UUID eventId) {
        EventRosterService.Csv csv = rosters.export(eventId, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(csv.fileName()).build().toString())
                .body(csv.body());
    }

    /** 내가 신청한 행사: 행사마다 마지막 신청 하나, 30개씩 */
    @GetMapping("/me/applications")
    ResponseEntity<ApplicationView.MyApplications> mine(SceneAuthentication user,
            @RequestParam(defaultValue = "UPCOMING") EventApplicationService.Scope scope,
            @RequestParam(required = false) @Nullable String cursor) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(applications.mine(user.userId(), scope, cursor));
    }

    // ── 요청 ──

    /** 글자는 NFC · 앞뒤 공백 정리 뒤 검사 (빈 문자열은 없음) */
    record FormRequest(@NotNull Integer version, @Nullable Instant closesAt, @NotNull Boolean collectContact,
            @NotNull Boolean collectAffiliation,
            @NotNull @Size(max = EventApplicationFormService.MAX_TICKETS) List<@NotNull @Valid TicketRequest> tickets,
            @NotNull @Size(max = EventApplicationFormService.MAX_QUESTIONS)
            List<@NotNull @Valid QuestionRequest> questions,
            @Nullable @Valid BankAccountRequest bankAccount) {

        EventApplicationFormService.FormInput toInput() {
            return new EventApplicationFormService.FormInput(closesAt, collectContact, collectAffiliation,
                    tickets.stream().map(t -> new EventApplicationFormService.TicketInput(t.ticketId(), t.name(),
                            t.price(), t.capacity())).toList(),
                    questions.stream().map(q -> new EventApplicationFormService.QuestionInput(q.questionId(),
                            q.label(), q.kind(), q.options() == null ? List.of() : q.options(),
                            q.required())).toList(),
                    bankAccount == null ? null
                            : new ApplicationForm.BankAccount(bankAccount.bankName(), bankAccount.accountNumber(),
                                    bankAccount.accountHolder()));
        }
    }

    record TicketRequest(@Nullable UUID ticketId,
            @NotBlank @Size(max = 30) @Pattern(regexp = EventController.LINE) @CleanText String name,
            @NotNull @Min(0) @Max(10_000_000) Integer price, @Nullable @Min(1) @Max(100_000) Integer capacity) {

        TicketRequest {
            name = ProfileText.clean(name);
        }
    }

    record QuestionRequest(@Nullable UUID questionId,
            @NotBlank @Size(max = 100) @Pattern(regexp = EventController.LINE) @CleanText String label,
            @NotNull ApplicationForm.QuestionKind kind,
            @Nullable @CleanText List<@NotBlank @Size(max = 50) @Pattern(regexp = EventController.LINE) String> options,
            @NotNull Boolean required) {

        QuestionRequest {
            label = ProfileText.clean(label);
            options = options == null ? null : options.stream().map(ProfileText::clean).toList();
        }
    }

    record BankAccountRequest(@NotBlank @Size(max = 20) @Pattern(regexp = EventController.LINE) String bankName,
            @NotBlank @Size(max = 30) @Pattern(regexp = "[0-9-]+") String accountNumber,
            @NotBlank @Size(max = 30) @Pattern(regexp = EventController.LINE) String accountHolder) {

        BankAccountRequest {
            bankName = ProfileText.clean(bankName);
            accountNumber = ProfileText.clean(accountNumber);
            accountHolder = ProfileText.clean(accountHolder);
        }
    }

    /**
     * @param realName 회원 실명이 비었을 때만 (있으면 무시)
     * @param answers  {질문 ID: 답}. 객관식은 보기 글자, 단답은 200자까지
     */
    record EventApplyRequest(@NotNull UUID ticketId, @Nullable @RealName String realName,
            @Nullable @Size(max = 30) @Pattern(regexp = "[0-9+\\- ]+") String contact,
            @Nullable @Size(max = 50) @Pattern(regexp = EventController.LINE) String affiliation,
            @Nullable @Size(max = 30) @Pattern(regexp = EventController.LINE) String depositorName,
            @Nullable Boolean depositConfirmed,
            @Nullable @Size(max = EventApplicationFormService.MAX_QUESTIONS) Map<String, String> answers,
            @NotNull Boolean agreed) {

        EventApplyRequest {
            realName = ProfileText.clean(realName);
            contact = ProfileText.clean(contact);
            affiliation = ProfileText.clean(affiliation);
            depositorName = ProfileText.clean(depositorName);
        }

        EventApplicationService.ApplyInput toInput() {
            return new EventApplicationService.ApplyInput(ticketId, realName, contact, affiliation, depositorName,
                    Boolean.TRUE.equals(depositConfirmed), answers == null ? Map.of() : answers, agreed);
        }
    }
}
