package scene.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/**
 * 행사 상세 (FN-69 · FN-9). 실명 · 계좌는 싣지 않는다.
 * {@code kind}는 업데이트하지 않은 앱이 읽는 옛 형태 하나, 화면은 {@code kinds}를 쓴다.
 * {@code manage}는 행사 관리자 · 서비스 관리자에게만 (검수 상태 · 고칠 때 보낼 판).
 * {@code commentCount}는 살아 있는 댓글 · 답글 수, {@code likedByMe}는 비로그인이면 거짓.
 * {@code externalClosesAt}은 외부 신청 마감: 신청 방식이 검수 중이면 공개본이 외부 신청이 아니어도 있을 수 있다.
 * {@code weekly}는 매주 하는 수업일 때만 (이때 일시는 첫 수업), {@code lastEndsAt}은 마지막 수업 · 행사가 끝나는 때.
 * {@code source}는 서비스가 공개된 게시물을 보고 정리한 행사일 때만 (이때 {@code host.nickname}은 주최 이름 글자).
 * {@code appliedMark}는 외부 신청 행사에 내가 남긴 '내가 신청했어요' 표시 (비로그인이면 거짓).
 * {@code oneDay}는 하루만 들을 수 있는 수업 ({@link OneDayClass}). 신청할 수 없으면 거짓.
 * {@code apply}는 앱 안 신청 행사의 신청 칸 (아니면 비움). {@code shareUrl}은 공유 링크 (설정이 없으면 비움)
 */
public record EventDetail(UUID eventId, EventStatus status, OldEventKind kind, List<EventKind> kinds,
        String title, Instant startsAt,
        Instant endsAt, Region region, String placeName, String address, boolean paid, ApplyMethod applyMethod,
        boolean onsiteAlso, @Nullable String externalUrl, List<Genre> genres, List<Poster> posters,
        @Nullable String description, @Nullable String eligibility, @Nullable String notes,
        @Nullable String instagramUrl, @Nullable String lineup, @Nullable Instant externalClosesAt, Host host, @Nullable Instant publishedAt,
        @Nullable Instant canceledAt, long likeCount, long commentCount, boolean likedByMe,
        ApplicationView.@Nullable EventApply apply, @Nullable Manage manage, @Nullable String shareUrl,
        @Nullable Source source, @Nullable WeeklyClass weekly, Instant lastEndsAt, boolean scrappedByMe,
        boolean appliedMark, boolean oneDay) {

    /**
     * 모은 행사의 출처.
     *
     * @param url       원본 게시물 (없으면 신청 주소)
     * @param priceNote '유료 · 무료' 대신 보일 글
     * @param details   시트에서 옮긴 칸. 목록에는 카드에 쓰는 것만
     */
    public record Source(@Nullable String url, LocalDate checkedOn, @Nullable String priceNote, TimeKnown timeKnown,
            @Nullable CollectedDetails details) {

        static @Nullable Source of(@Nullable CollectedSource source, @Nullable String instagramUrl,
                @Nullable String externalUrl) {
            return source == null ? null : new Source(instagramUrl != null ? instagramUrl : externalUrl,
                    source.checkedOn(), source.priceNote(), source.timeKnown(), source.details());
        }
    }

    /** 포스터 한 장 (공개 사진, 순서대로) */
    public record Poster(UUID photoId, String url, String thumbnailUrl) {
    }

    /**
     * 주최. 동아리 행사 = {@code club}, 개인 행사 = 등록한 사람의 전역 닉네임
     * (탈퇴 등으로 닉네임이 없으면 둘 다 비고, 앱은 "(탈퇴한 회원)")
     */
    public record Host(@Nullable HostClub club, @Nullable String nickname) {
    }

    public record HostClub(UUID clubId, String name) {
    }

    /**
     * @param manageable 지금 이 행사를 고칠 수 있나 (서비스 관리자는 볼 수만 있다)
     * @param version    고치기 요청에 보낼 판
     * @param review     마지막 검수 회차
     * @param form       수정 화면에 채울 검수 대상 8칸: 대기 중인 수정본이 있으면 그 값, 없으면 지금 값.
     *                   공개본으로 채워 그대로 보내면 대기 수정본이 되돌려진다
     */
    public record Manage(boolean manageable, int version, @Nullable Review review, EventFields form) {
    }

    /** @param version 승인 · 반려에 보낼 판 (서비스 관리자가 본 내용) */
    public record Review(UUID reviewId, RevisionKind kind, RevisionStatus status, int version,
            @Nullable String rejectReason, @Nullable Instant reviewedAt) {
    }
}
