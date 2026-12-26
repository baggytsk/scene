package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.Nickname;
import scene.user.ProfileText;
import scene.user.RealName;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 가입 신청 · 승인 · 거절 (FN-68 · 63) · 나가기 · 강퇴 (FN-2) · 내 동아리 */
@RestController
class MembershipController {

    /** 한 줄 글자 (줄바꿈 같은 제어 문자 없음) */
    private static final String LINE = "[^\\p{Cntrl}]*";

    private final MembershipService memberships;
    private final MembershipQueryService query;
    private final JoinQuestionService questions;
    private final ClubHistoryQueryService history;

    MembershipController(MembershipService memberships, MembershipQueryService query,
            JoinQuestionService questions, ClubHistoryQueryService history) {
        this.memberships = memberships;
        this.query = query;
        this.questions = questions;
        this.history = history;
    }

    @GetMapping("/me/clubs")
    MembershipQueryService.Items<MembershipQueryService.MyClub> myClubs(SceneAuthentication user) {
        return query.myClubs(user.userId());
    }

    /** 90일 안에 거절된 내 신청. 활동 · 대기는 {@code /me/clubs}에 */
    @GetMapping("/me/club-applications/rejected")
    MembershipQueryService.Items<MembershipQueryService.RejectedApplication> rejectedApplications(
            SceneAuthentication user) {
        return query.rejectedApplications(user.userId());
    }

    /** 실명이 회원 정보에 없으면 필수. 닉네임 · 소개는 비우면 예전 동아리 값(없으면 전역 값). 동의는 필수 */
    @PostMapping("/clubs/{clubId}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    ApplyResponse apply(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody ApplyRequest body) {
        return new ApplyResponse(memberships.apply(clubId, user.userId(),
                new MembershipService.Application(body.realName(), body.nickname(), body.bio(), body.reason(), body.answers())));
    }

    @DeleteMapping("/clubs/{clubId}/applications/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(SceneAuthentication user, @PathVariable UUID clubId) {
        memberships.cancel(clubId, user.userId());
    }

    /** 본인 신청: 대기면 낸 내용, 90일 안에 거절됐으면 날짜와 전달된 사유, 아니면 비어 있다 */
    @GetMapping("/clubs/{clubId}/applications/me")
    MembershipQueryService.MyApplicationResponse myApplication(SceneAuthentication user, @PathVariable UUID clubId) {
        return query.myApplication(clubId, user.userId());
    }

    @GetMapping("/clubs/{clubId}/join-questions")
    MembershipQueryService.Items<JoinQuestion> questions(SceneAuthentication user, @PathVariable UUID clubId) {
        return questions.questions(clubId, user.userId());
    }

    @PutMapping("/clubs/{clubId}/join-questions")
    MembershipQueryService.Items<JoinQuestion> saveQuestions(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody JoinQuestionsRequest body) {
        return questions.save(clubId, user.userId(), body.questions().stream()
                .map(q -> new JoinQuestionService.Input(q.questionId(), q.label(), q.kind(),
                        q.options() == null ? List.of() : q.options(), q.required()))
                .toList());
    }

    /** 활동하다 나갔거나 내보낸 사람. 끝난 날 최근순 */
    @GetMapping("/clubs/{clubId}/members/past")
    ClubHistoryQueryService.HistoryPage<ClubHistoryQueryService.PastMember> pastMembers(@PathVariable UUID clubId,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return history.pastMembers(clubId, cursor, size);
    }

    @GetMapping("/clubs/{clubId}/applications")
    MembershipQueryService.Items<MembershipQueryService.Applicant> applications(@PathVariable UUID clubId) {
        return query.applications(clubId);
    }

    @PostMapping("/clubs/{clubId}/applications/{userId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId) {
        memberships.approve(clubId, user.userId(), userId);
    }

    /** 사유는 선택 */
    @PostMapping("/clubs/{clubId}/applications/{userId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId,
            @Valid @RequestBody(required = false) @Nullable RejectRequest body) {
        memberships.reject(clubId, user.userId(), userId, body == null ? null : body.reason(),
                body != null && Boolean.TRUE.equals(body.shareReason()));
    }

    @DeleteMapping("/clubs/{clubId}/members/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(SceneAuthentication user, @PathVariable UUID clubId) {
        memberships.leave(clubId, user.userId());
    }

    @DeleteMapping("/clubs/{clubId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void kick(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId) {
        memberships.kick(clubId, user.userId(), userId);
    }

    /**
     * @param reason  가입 이유
     * @param answers {질문 번호: 답}. 새 앱은 질문이 없어도 빈 묶음을 보낸다. 빠지면 질문을 모르는 옛 앱으로 본다
     */
    record ApplyRequest(@Nullable @RealName String realName, @Nullable @Nickname @CleanText String nickname,
            @Nullable @Size(max = 30) @CleanText String bio, @Nullable @Size(max = 100) String reason,
            @Nullable @JsonDeserialize(using = AnswersDeserializer.class) Map<UUID, String> answers,
            @NotNull @AssertTrue Boolean agreed) {

        ApplyRequest {
            realName = ProfileText.clean(realName);
            nickname = ProfileText.clean(nickname);
            bio = ProfileText.clean(bio);
            reason = ProfileText.clean(reason);
        }
    }

    record ApplyResponse(MembershipStatus status) {
    }

    record JoinQuestionsRequest(
            @NotNull @Size(max = JoinQuestionService.MAX_QUESTIONS) List<@NotNull @Valid JoinQuestionRequest> questions) {
    }

    record JoinQuestionRequest(@Nullable UUID questionId,
            @NotBlank @Size(max = 60) @Pattern(regexp = LINE) @CleanText String label,
            @NotNull JoinQuestion.Kind kind,
            @Nullable @Size(max = 10) @CleanText List<@NotBlank @Size(max = 30) @Pattern(regexp = LINE) String> options,
            @NotNull Boolean required) {

        JoinQuestionRequest {
            label = ProfileText.clean(label);
            options = options == null ? null : options.stream().map(ProfileText::clean).toList();
        }
    }

    /** @param shareReason 사유를 신청자에게도 보인다. 빠지면(옛 앱) 운영진 기록에만 남는다 */
    record RejectRequest(@Nullable @Size(max = 200) @CleanText String reason, @Nullable Boolean shareReason) {

        RejectRequest {
            reason = ProfileText.clean(reason);
        }
    }
}
