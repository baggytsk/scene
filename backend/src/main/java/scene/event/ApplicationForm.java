package scene.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 신청 양식 (FN-10 · FN-49). 행사와 1:1. 신청 종류는 따로({@link Ticket}).
 *
 * @param closesAt 신청 마감 (비면 행사 시작). 판정은 {@link #deadline}
 */
record ApplicationForm(@Nullable Instant closesAt, boolean collectContact, boolean collectAffiliation,
        List<Question> questions, @Nullable BankAccount account) {

    /** 신청 마감: 늘 {@code min(closesAt, 행사 시작)} (일시가 앞당겨져도 마감을 고칠 필요가 없게) */
    Instant deadline(Instant startsAt) {
        return closesAt != null && closesAt.isBefore(startsAt) ? closesAt : startsAt;
    }

    /** 질문. 객관식이면 보기 1~20개, 단답이면 보기 없음 */
    public record Question(UUID questionId, String label, QuestionKind kind, List<String> options, boolean required) {
    }

    public enum QuestionKind {
        SHORT, CHOICE
    }

    public record BankAccount(String bankName, String accountNumber, String accountHolder) {
    }

    /** 신청 종류 한 줄 (지우지 않은 것) */
    record Ticket(long id, UUID publicId, String name, int price, @Nullable Integer capacity, int appliedCount) {

        boolean full() {
            return capacity != null && appliedCount >= capacity;
        }

        @Nullable Integer remaining() {
            return capacity == null ? null : Math.max(0, capacity - appliedCount);
        }
    }
}
