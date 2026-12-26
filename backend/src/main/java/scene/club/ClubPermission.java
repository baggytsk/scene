package scene.club;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** 역할에 붙는 권한 9개 (ADR-002). 보기는 활동 멤버십이면 누구나라서 여기에 없다 */
public enum ClubPermission {
    POST_WRITE,
    RESERVATION_CREATE,
    /** 공지 쓰기 · 고정 · 남의 공지 지우기 */
    NOTICE_MANAGE,
    /** 남의 글과 댓글(공지에 달린 댓글 포함) 지우기 */
    POST_MANAGE,
    RESERVATION_APPROVE,
    RESOURCE_MANAGE,
    /** 물품 등록 · 고치기 · 지우기. 대여 승인은 {@link #RESERVATION_APPROVE} */
    ITEM_MANAGE,
    MEMBER_MANAGE,
    CLUB_MANAGE;

    /** 운영 권한: 글쓰기 · 예약하기를 뺀 전부. 운영진 역할과 매니저로만 새로 줄 수 있다 */
    static final Set<ClubPermission> OPERATION =
            Collections.unmodifiableSet(EnumSet.complementOf(EnumSet.of(POST_WRITE, RESERVATION_CREATE)));
}
