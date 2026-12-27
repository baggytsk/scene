package scene.common.error;

import org.springframework.http.HttpStatus;

/**
 * 앱이 분기하는 에러 `code` 목록. 응답 본문의 `code`는 이 이름 그대로 나간다.
 * 이름은 바꾸지 않는다 (앱이 의존). 문구(detail)는 사람이 읽는 기본 문구라 바꿔도 된다.
 */
public enum ErrorCode {

    // 공통: 요청 형식
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다."),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력값을 확인해 주세요."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "이 요청을 할 권한이 없습니다."),

    // 인증 · 접근 (앱은 TOKEN_EXPIRED면 refresh, SESSION_ENDED면 만료 안내, UNAUTHORIZED는 로그인하지 않음)
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다."),
    SESSION_ENDED(HttpStatus.UNAUTHORIZED, "로그인이 풀렸습니다. 다시 로그인해 주세요."),
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "이용이 정지된 계정입니다."),
    WITHDRAWAL_PENDING(HttpStatus.FORBIDDEN, "탈퇴 신청 중인 계정입니다."),
    REAUTH_REQUIRED(HttpStatus.FORBIDDEN, "본인 확인이 필요합니다. thescene.co.kr이나 새 버전 앱에서 다시 로그인해 확인해 주세요."),
    REAUTH_MISMATCH(HttpStatus.FORBIDDEN, "지금 로그인한 계정과 다른 계정입니다. 가입한 계정으로 확인해 주세요."),
    ORIGIN_NOT_ALLOWED(HttpStatus.FORBIDDEN, "허용되지 않은 출처의 요청입니다."),

    NOT_FOUND(HttpStatus.NOT_FOUND, "찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "지원하지 않는 응답 형식입니다."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청이 너무 큽니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 본문 형식입니다."),

    // 공통: 서버
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다. 잠시 뒤 다시 시도해 주세요."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤 다시 시도해 주세요."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 뒤 다시 시도해 주세요."),

    // 회원
    ALREADY_SIGNED_UP(HttpStatus.CONFLICT, "이미 가입한 계정입니다."),
    // 신고 · 이용 정지
    REPORT_TARGET_NOT_FOUND(HttpStatus.NOT_FOUND, "이미 지워졌거나 볼 수 없는 내용입니다."),
    REPORT_OWN_CONTENT(HttpStatus.CONFLICT, "내 것은 신고할 수 없습니다."),
    ALREADY_REPORTED(HttpStatus.CONFLICT, "이미 신고했습니다. 확인하고 있으니 기다려 주세요."),
    REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "신고를 찾을 수 없습니다."),
    REPORT_ALREADY_DONE(HttpStatus.CONFLICT, "다른 관리자가 이미 처리한 신고입니다."),
    SERVICE_ADMIN_PROTECTED(HttpStatus.CONFLICT, "서비스 관리자는 정지할 수 없습니다."),
    LAST_SERVICE_ADMIN(HttpStatus.CONFLICT, "마지막 관리자는 뺄 수 없습니다. 다른 관리자를 먼저 추가해 주세요."),
    ALREADY_SUSPENDED(HttpStatus.CONFLICT, "이미 같거나 더 긴 기간으로 정지되어 있습니다."),
    SUSPENSION_NOT_FOUND(HttpStatus.NOT_FOUND, "정지 기록을 찾을 수 없습니다."),

    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다."),
    NICKNAME_TAKEN(HttpStatus.CONFLICT, "이미 쓰고 있는 닉네임입니다."),
    TERMS_NOT_AGREED(HttpStatus.BAD_REQUEST, "필수 약관에 동의해 주세요."),
    NICKNAME_CHANGE_TOO_SOON(HttpStatus.CONFLICT, "닉네임은 30일에 한 번 바꿀 수 있습니다."),
    REAL_NAME_LOCKED(HttpStatus.CONFLICT, "실명은 한 번만 고칠 수 있습니다."),

    // 사진
    PHOTO_FORMAT(HttpStatus.BAD_REQUEST, "jpg · png 사진만 올릴 수 있습니다."),
    PHOTO_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "사진이 너무 큽니다."),
    PHOTO_FILES_REMAIN(HttpStatus.SERVICE_UNAVAILABLE, "내용은 바뀌었지만 사진 파일을 지우지 못했습니다. 새벽에 자동으로 다시 지웁니다."),
    PHOTO_NOT_USABLE(HttpStatus.BAD_REQUEST, "이 사진은 쓸 수 없습니다. 다시 올려 주세요."),

    // 동아리
    CLUB_NOT_FOUND(HttpStatus.NOT_FOUND, "동아리를 찾을 수 없습니다."),
    CLUB_NAME_TAKEN(HttpStatus.CONFLICT, "같은 학교에 같은 이름의 동아리가 있습니다."),
    CLUB_NAME_CHANGE_TOO_SOON(HttpStatus.CONFLICT, "동아리 이름은 30일에 한 번 바꿀 수 있습니다."),
    CLUB_NAME_CHANGED(HttpStatus.CONFLICT, "그 사이 동아리 이름이 바뀌었습니다. 다시 확인해 주세요."),
    ROLE_NAME_TAKEN(HttpStatus.CONFLICT, "같은 이름의 역할이 있습니다."),
    MEMBERSHIP_EXISTS(HttpStatus.CONFLICT, "이미 가입했거나 가입 신청한 동아리입니다."),
    CLUB_NOT_RECRUITING(HttpStatus.CONFLICT, "지금은 부원을 모집하지 않는 동아리입니다."),
    JOIN_QUESTIONS_CHANGED(HttpStatus.CONFLICT, "가입 질문이 바뀌었습니다. 질문을 다시 확인해 주세요."),
    REAL_NAME_REQUIRED(HttpStatus.BAD_REQUEST, "실명을 입력해 주세요."),
    APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "처리할 가입 신청이 없습니다."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "동아리 부원이 아닙니다."),
    OWNER_MUST_TRANSFER(HttpStatus.CONFLICT, "소유자인 동아리가 있어 탈퇴할 수 없습니다. 먼저 소유자를 넘기거나 동아리를 지워 주세요."),
    CLUB_OWNER_CHANGED(HttpStatus.CONFLICT, "그 사이 소유자가 바뀌었습니다. 다시 확인해 주세요."),
    NEW_OWNER_NOT_ALLOWED(HttpStatus.CONFLICT, "새 소유자로 고를 수 없는 회원입니다. 목록을 다시 확인해 주세요."),
    OWNER_PROTECTED(HttpStatus.CONFLICT, "소유자는 나가거나 내보낼 수 없습니다. 먼저 소유자를 넘겨 주세요."),
    ROLE_NOT_FOUND(HttpStatus.NOT_FOUND, "역할을 찾을 수 없습니다."),
    ROLE_IS_DEFAULT_JOIN(HttpStatus.CONFLICT, "가입 기본 역할은 지울 수 없습니다. 가입 기본 역할을 바꾼 뒤 지워 주세요."),
    JOIN_ROLE_TOO_BROAD(HttpStatus.CONFLICT, "가입 기본 역할에는 부원 · 역할 관리나 동아리 정보 · 행사 권한을 둘 수 없습니다."),
    OPERATION_PERMISSION_NOT_ALLOWED(HttpStatus.CONFLICT, "운영 권한은 운영진 역할이나 매니저에게만 줄 수 있습니다. 부원 관리에서 매니저로 정해 주세요."),
    STAFF_ROLE_REQUIRED(HttpStatus.CONFLICT, "운영진 역할은 지울 수 없습니다. 이름과 권한은 바꿀 수 있습니다."),
    STAFF_ROLE_NOT_FOR_JOIN(HttpStatus.CONFLICT, "운영진 역할은 가입 기본 역할로 고를 수 없습니다."),
    CLUB_HAS_MEMBERS(HttpStatus.CONFLICT, "부원이 남아 있는 동아리는 지울 수 없습니다. 부원을 내보내거나 소유자를 넘긴 뒤 지워 주세요."),

    // 연습 공간 · 예약
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "공간을 찾을 수 없습니다."),
    RESOURCE_NAME_TAKEN(HttpStatus.CONFLICT, "같은 이름의 공간이나 물품이 있습니다."),
    ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "물품을 찾을 수 없습니다."),
    ITEM_NOT_RETURNED(HttpStatus.CONFLICT, "아직 반납되지 않은 물품은 지울 수 없습니다. 반납 처리한 뒤 다시 시도해 주세요."),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "예약을 찾을 수 없습니다."),
    RESERVATION_CONFLICT(HttpStatus.CONFLICT, "이미 확정된 예약과 시간이 겹칩니다."),
    RESERVATION_DUPLICATE_PENDING(HttpStatus.CONFLICT, "같은 시간에 이미 승인을 기다리는 예약이 있습니다."),
    RESERVATION_STATE_CHANGED(HttpStatus.CONFLICT, "예약 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도해 주세요."),
    RETURN_NOT_FOUND(HttpStatus.NOT_FOUND, "사용 후 기록을 찾을 수 없습니다."),
    RETURN_CLOSED(HttpStatus.CONFLICT, "사용 후 기록은 예약이 끝난 뒤 24시간 안에만 남길 수 있습니다."),
    RETURN_CONFIRMED(HttpStatus.CONFLICT, "이미 확인된 기록은 고칠 수 없습니다."),
    RESERVATION_IN_PAST(HttpStatus.BAD_REQUEST, "지난 시간은 예약할 수 없습니다."),
    RESERVATION_TOO_LONG(HttpStatus.BAD_REQUEST, "한 번에 예약할 수 있는 시간을 넘었습니다."),
    OUTSIDE_BOOKING_WINDOW(HttpStatus.BAD_REQUEST, "아직 예약할 수 없는 날짜입니다."),
    RESERVATION_OUTSIDE_HOURS(HttpStatus.BAD_REQUEST, "이 공간을 예약할 수 있는 시간이 아닙니다. 예약 가능 시간을 확인해 주세요."),
    RESERVATION_NOTICE_REQUIRED(HttpStatus.BAD_REQUEST, "주의사항 동의가 필요한 공간입니다. 앱을 업데이트한 뒤 다시 예약해 주세요."),
    RESERVATION_NOTICE_CHANGED(HttpStatus.CONFLICT, "주의사항이 바뀌었습니다. 다시 확인하고 동의해 주세요."),
    BLOCK_OVERLAPS(HttpStatus.CONFLICT, "차단할 시간에 확정된 예약이 있습니다. 목록을 확인하고 다시 보내면 그 예약을 취소하고 차단합니다."),
    MAINTENANCE_OVERLAPS_BLOCK(HttpStatus.CONFLICT, "이 기간에 차단한 시간이 있습니다. 먼저 풀어 주세요."),
    RECURRENCE_NOT_FOUND(HttpStatus.NOT_FOUND, "정기 예약을 찾을 수 없습니다."),
    RECURRENCE_OVERLAPS(HttpStatus.CONFLICT, "이미 확정된 예약과 겹치는 회차가 있습니다. 목록을 확인하고 다시 보내면 그 회차를 건너뜁니다."),

    // 게시판
    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "글을 찾을 수 없습니다."),
    COMMENT_NOT_ALLOWED(HttpStatus.FORBIDDEN, "댓글을 쓸 수 없는 글입니다."),
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "댓글을 찾을 수 없습니다."),
    POST_NOT_NOTICE(HttpStatus.CONFLICT, "공지만 고정할 수 있습니다."),
    PIN_LIMIT(HttpStatus.CONFLICT, "고정 공지는 3개까지입니다. 하나를 풀고 다시 고정해 주세요."),
    POST_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "카테고리를 찾을 수 없습니다. 다시 골라 주세요."),
    POST_CATEGORY_NAME_TAKEN(HttpStatus.CONFLICT, "이미 있는 카테고리 이름입니다."),
    POST_CATEGORY_LIMIT(HttpStatus.CONFLICT, "카테고리는 5개까지 만들 수 있습니다."),
    POST_CATEGORIES_CHANGED(HttpStatus.CONFLICT, "카테고리가 바뀌었습니다. 다시 확인해 주세요."),
    REPLY_DEPTH(HttpStatus.BAD_REQUEST, "답글에는 답글을 달 수 없습니다."),

    // 알림
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."),

    // 서비스 공지 (FN-51)
    SERVICE_NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND, "내렸거나 없는 공지입니다."),
    SERVICE_NOTICE_LOCKED(HttpStatus.CONFLICT, "중요 공지는 고칠 수 없습니다. 내리고 새로 올려 주세요."),
    SERVICE_NOTICE_DUPLICATE(HttpStatus.CONFLICT, "방금 같은 제목으로 올린 공지가 있습니다. 전체 공지를 확인해 주세요."),

    // 행사 · 검수 (FN-9 · FN-51)
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "행사를 찾을 수 없습니다."),
    EVENT_STALE(HttpStatus.CONFLICT, "다른 사람이 먼저 행사를 고쳤습니다. 새로 고친 뒤 다시 시도해 주세요."),
    EVENT_IMPORT_CHANGED(HttpStatus.CONFLICT, "그사이 같은 행사가 생겼습니다. 미리 보기를 다시 확인해 주세요."),
    EVENT_SHEET_OFF(HttpStatus.SERVICE_UNAVAILABLE, "시트 연결이 설정되지 않았거나 구글 키가 맞지 않습니다."),
    EVENT_SHEET_NO_ACCESS(HttpStatus.CONFLICT, "시트나 포스터 폴더를 열 수 없습니다. 공유를 확인해 주세요."),
    EVENT_SHEET_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "구글이 응답하지 않습니다. 잠시 뒤 다시 눌러 주세요."),
    EVENT_SHEET_LAYOUT(HttpStatus.CONFLICT, "시트의 탭 이름이나 칸 순서가 바뀌었습니다. 원래대로 돌린 뒤 다시 불러와 주세요."),
    EVENT_SHEET_EMPTY(HttpStatus.CONFLICT, "시트에 등록 예정이나 등록 완료인 행사가 없습니다."),
    EVENT_SHEET_TOO_MANY(HttpStatus.CONFLICT, "한 번에 200건까지 읽을 수 있습니다. 지난 행사를 아카이브 탭으로 옮겨 주세요."),
    EVENT_POSTER_NOT_FOUND(HttpStatus.NOT_FOUND, "포스터 폴더에서 파일을 찾지 못했습니다. 시트를 다시 불러와 주세요."),
    EVENT_CREATION_OFF(HttpStatus.CONFLICT, "지금은 행사를 새로 올리거나 이 내용을 바꿀 수 없어요."),
    EVENT_CANCELED(HttpStatus.CONFLICT, "취소된 행사입니다."),
    EVENT_NOT_EXTERNAL(HttpStatus.CONFLICT, "앱 밖에서 신청하는 행사에만 표시할 수 있습니다."),
    EVENT_ENDED(HttpStatus.CONFLICT, "이미 끝난 행사입니다."),
    EVENT_NOT_PUBLISHED(HttpStatus.CONFLICT, "공개된 행사만 취소할 수 있습니다."),
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "검수 요청을 찾을 수 없습니다."),
    REVIEW_ALREADY_DONE(HttpStatus.CONFLICT, "이미 처리된 검수 요청입니다."),
    REVIEW_STALE(HttpStatus.CONFLICT, "내용이 바뀌었습니다. 새로 고친 뒤 다시 확인해 주세요."),
    EVENT_HAS_APPLICANTS(HttpStatus.CONFLICT, "신청한 사람이 있는 행사입니다. 먼저 행사를 취소해 주세요."),

    // 행사 신청 (FN-10 · FN-49)
    EVENT_APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "신청 내역을 찾을 수 없습니다."),
    APPLICATION_EXISTS(HttpStatus.CONFLICT, "이미 신청한 행사입니다."),
    APPLY_CLOSED(HttpStatus.CONFLICT, "신청을 받지 않는 행사입니다."),
    APPLY_LIMIT(HttpStatus.CONFLICT, "이 행사에는 더 신청할 수 없습니다."),
    TICKET_FULL(HttpStatus.CONFLICT, "정원이 찼습니다."),
    FORM_LOCKED(HttpStatus.CONFLICT, "신청한 사람이 있어 바꿀 수 없는 내용입니다."),
    ACCOUNT_LOCKED(HttpStatus.CONFLICT, "공개된 행사의 입금 계좌는 서비스 관리자에게 바꿔 달라고 요청해 주세요.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }

    /**
     * Spring · 서블릿 컨테이너가 상태 코드만 정한 에러(깨진 JSON · 405 · `/error` 등)의 `code`.
     * 목록에 없는 상태는 4xx면 MALFORMED_REQUEST, 그 밖은 INTERNAL_ERROR.
     */
    public static ErrorCode forStatus(int status) {
        return switch (status) {
            case 400 -> MALFORMED_REQUEST;
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 413 -> PAYLOAD_TOO_LARGE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 429 -> TOO_MANY_REQUESTS;
            case 503 -> SERVICE_UNAVAILABLE;
            default -> status >= 400 && status < 500 ? MALFORMED_REQUEST : INTERNAL_ERROR;
        };
    }
}
