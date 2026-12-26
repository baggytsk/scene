package scene.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 신청 화면 응답 모양 (FN-10 · FN-49) */
public final class ApplicationView {

    private ApplicationView() {
    }

    /**
     * 신청 종류. 정원 · 남은 자리 · 신청 중 수는 행사를 관리하는 사람에게만 준다. 다른 사람은 찼는지만 안다.
     *
     * @param capacity     정원 (행사 관리자에게만. 정원이 없으면 비움)
     * @param remaining    남은 자리 (행사 관리자에게만. 정원이 없으면 비움)
     * @param appliedCount 신청 중 수 (행사 관리자에게만)
     * @param full         정원이 찼음
     */
    public record ApplicationTicket(UUID ticketId, String name, int price, @Nullable Integer capacity,
            @Nullable Integer remaining, @Nullable Integer appliedCount, boolean full) {
    }

    /**
     * 신청 양식. 양식이 아직 없으면 빈 양식.
     *
     * @param closesAt       운영진이 정한 신청 마감 (비면 행사 시작이 마감)
     * @param bankAccount    입금 계좌: 유료 종류가 있을 때 (행사 관리자는 늘)
     * @param consentVersion 신청할 때 보여 줄 제3자 제공 동의 문구의 판
     * @param manage         행사 관리자에게만
     */
    public record ApplicationFormView(@Nullable Instant closesAt, boolean collectContact, boolean collectAffiliation,
            List<ApplicationTicket> tickets, List<ApplicationForm.Question> questions,
            ApplicationForm.@Nullable BankAccount bankAccount, String consentVersion,
            @Nullable ApplicationFormManage manage) {
    }

    /**
     * @param version       양식 · 행사 저장에 보낼 판 (행사 상세 {@code manage.version}과 같다)
     * @param hasApplicants 신청 중인 사람이 있으면 가격 · 질문 · 받을 정보 · 신청 중인 종류 빼기를 못 바꾼다
     */
    public record ApplicationFormManage(int version, boolean hasApplicants) {
    }

    public enum ApplyState {
        /** 양식이 없거나 종류가 없음 */
        PREPARING,
        OPEN,
        /** 마감 · 시작이 지났거나 행사 취소 */
        CLOSED,
        /** 모든 종류가 찼음 */
        FULL
    }

    /**
     * 행사 상세의 신청 칸 (앱 안 신청 행사만).
     *
     * @param closesAt 실제 마감 = {@code min(운영진 마감, 행사 시작)}. 매주 하는 수업은 운영진 마감 (비면 수시 신청)
     * @param mine     내 신청 중인 신청 (로그인 · 신청 중일 때)
     */
    public record EventApply(ApplyState state, @Nullable Instant closesAt, List<ApplicationTicket> tickets,
            @Nullable MyApplicationRef mine) {
    }

    public record MyApplicationRef(UUID applicationId, UUID ticketId) {
    }

    /** 신청 결과 */
    public record ApplicationCreated(UUID applicationId, UUID ticketId, Instant appliedAt) {
    }

    /** 내가 신청한 행사 한 줄: 행사마다 마지막 신청 */
    public record MyApplication(UUID applicationId, ApplicationStatus status, @Nullable CancelReason cancelReason,
            UUID ticketId, String ticketName, int price, Instant appliedAt, @Nullable Instant canceledAt,
            MyEvent event) {
    }

    public record MyEvent(UUID eventId, EventStatus status, OldEventKind kind, String title, Instant startsAt,
            Instant endsAt, String placeName, @Nullable String posterThumbnailUrl, @Nullable WeeklyClass weekly) {
    }

    public record MyApplications(List<MyApplication> items, @Nullable String nextCursor) {
    }

    public enum ApplicationStatus {
        APPLIED, CANCELED
    }

    /** 본인 취소 · 탈퇴 · 정지 (탈퇴 · 정지는 18 · 19가 붙인다) */
    public enum CancelReason {
        SELF, WITHDRAWAL, SUSPENSION
    }
}
