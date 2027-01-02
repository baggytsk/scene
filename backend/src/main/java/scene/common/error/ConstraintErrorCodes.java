package scene.common.error;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

/**
 * DB 제약 위반 → 에러 `code` 표 (한 곳).
 *
 * <p>서비스가 먼저 확인한다(예: 닉네임 중복 조회). DB 제약은 동시에 들어온 요청을 막는 마지막 방어선이고,
 * 이 표는 그때의 응답을 정한다. 표에 없는 제약이 터지면 서비스가 먼저 막았어야 할 버그라 500으로 둔다.
 *
 * <p>새 SQL에 제약 · 유일 인덱스를 더하면 {@link #MAPPED}이나 {@link #NOT_FROM_USER_INPUT} 중 한 곳에 넣는다.
 * 빠뜨리면 테스트가 실패한다.
 */
public final class ConstraintErrorCodes {

    /** 동시 요청으로 터질 수 있는 제약 → 앱에 알릴 code */
    static final Map<String, ErrorCode> MAPPED = Map.ofEntries(
            Map.entry("users_nickname_lower_key", ErrorCode.NICKNAME_TAKEN),
            Map.entry("login_methods_provider_user_key", ErrorCode.ALREADY_SIGNED_UP),
            Map.entry("clubs_school_name_key", ErrorCode.CLUB_NAME_TAKEN),
            Map.entry("club_roles_club_name_key", ErrorCode.ROLE_NAME_TAKEN),
            Map.entry("club_memberships_club_user_key", ErrorCode.MEMBERSHIP_EXISTS),
            Map.entry("resources_club_name_key", ErrorCode.RESOURCE_NAME_TAKEN),
            Map.entry("reservations_no_overlap", ErrorCode.RESERVATION_CONFLICT),
            // 다른 행사의 포스터: 서비스가 이 행사의 사진만 다시 쓰게 막지만, 혹시 터지면 쓸 수 없는 사진으로
            Map.entry("event_photos_photo_id_key", ErrorCode.PHOTO_NOT_USABLE),
            Map.entry("post_photos_photo_id_key", ErrorCode.PHOTO_NOT_USABLE),
            Map.entry("post_categories_club_name_key", ErrorCode.POST_CATEGORY_NAME_TAKEN),
            // 같은 사람이 동시에 두 번 신청
            Map.entry("event_applications_one_applied_idx", ErrorCode.APPLICATION_EXISTS));

    /** 사용자 입력으로는 터지지 않는 제약 (서버가 만드는 값이거나 서비스가 먼저 막는다). 터지면 500 */
    static final Set<String> NOT_FROM_USER_INPUT = Set.of(
            // 기본 키 · 공개 ID: 서버(DB)가 만든다
            "users_pkey", "users_public_id_key", "users_public_id_v7_check",
            "login_methods_pkey",
            "schools_pkey", "schools_public_id_key", "schools_public_id_v7_check", "schools_region_check",
            "clubs_pkey", "clubs_public_id_key", "clubs_public_id_v7_check",
            "club_roles_pkey", "club_roles_public_id_key", "club_roles_public_id_v7_check",
            "club_role_permissions_pkey",
            "club_memberships_pkey",
            "membership_history_pkey",
            "login_sessions_pkey", "login_sessions_public_id_key", "login_sessions_public_id_v7_check",
            "oauth_exchange_codes_pkey", "oauth_exchange_codes_code_hash_key",
            "photos_pkey", "photos_public_id_key", "photos_public_id_v7_check",
            "notifications_pkey", "notifications_public_id_key", "notifications_public_id_v7_check",
            "club_role_history_pkey",
            // 알림 중복 방지 키: ON CONFLICT DO NOTHING으로 쓰므로 위반이 터지지 않는다
            "notifications_dedupe_key_key",
            // 일괄 처리: 서버(ShedLock · 실행 기록)만 쓴다
            "shedlock_pkey", "batch_runs_pkey", "batch_runs_result_check", "batch_runs_finished_check",
            "club_genres_pkey",
            // 포지션 · 정기 연습 · 이름 기록: 값은 입력 검증과 서비스가 먼저 막고, 포지션은 ON CONFLICT로 쓴다
            "user_positions_pkey", "user_positions_user_fkey", "user_positions_joined_year_check",
            "user_positions_genres_check", "club_memberships_cohort_check",
            "club_practice_times_pkey", "club_practice_times_club_fkey", "club_practice_times_weekday_check",
            "club_practice_times_length_check",
            "club_name_history_pkey", "club_name_history_club_fkey", "club_name_history_actor_fkey",
            "club_name_history_reason_check",
            // 복합 외래 키가 가리키려고 두는 유일 제약 (행마다 이미 유일한 열을 묶음)
            "club_roles_club_id_id_key", "club_memberships_club_user_status_key", "photos_club_id_id_key",
            // 학교 목록은 기준 데이터 (마이그레이션으로만 넣는다)
            "schools_name_key",
            // 값 범위 · 형식: 입력 검증이 먼저 막는다
            "users_status_check", "users_nickname_required_check", "users_withdrawn_anonymized_check",
            "users_nickname_length_check", "users_real_name_length_check",
            "users_nickname_nfc_check", "users_real_name_nfc_check", "users_withdrawal_requested_check",
            "login_methods_provider_check",
            "clubs_type_check", "clubs_join_policy_check", "clubs_school_by_type_check",
            "clubs_name_length_check", "clubs_name_nfc_check",
            "clubs_owner_status_check", "clubs_owner_by_deleted_check", "clubs_region_check",
            "club_genres_genre_check",
            "club_roles_name_length_check", "club_roles_name_nfc_check",
            // 운영진 표시: 동아리를 만들 때 서버만 붙인다. 한 사람만 쓰는 역할은 만들지 않는다
            "club_roles_member_key", "club_roles_staff_key", "club_roles_staff_shared_check",
            "club_role_permissions_permission_check",
            "club_memberships_status_check", "club_memberships_role_by_status_check",
            "club_memberships_apply_reason_check",
            "club_memberships_end_reason_check",
            "club_memberships_nickname_length_check", "club_memberships_nickname_nfc_check",
            "membership_history_action_check", "club_role_history_action_check",
            // 로그인 세션: 서버가 만든 값만 들어간다 (사용자 입력 없음)
            "login_sessions_client_check", "login_sessions_refresh_hash_length_check",
            "login_sessions_previous_refresh_hash_length_check", "login_sessions_revoke_reason_check",
            "login_sessions_revoked_check", "login_sessions_expiry_check",
            "oauth_exchange_codes_code_hash_length_check", "oauth_exchange_codes_code_challenge_length_check",
            "oauth_exchange_codes_provider_check", "oauth_exchange_codes_purpose_check",
            // 쓴 로그인 nonce: SHA-256만 넣고, 겹치면 ON CONFLICT로 넘어간다
            "used_login_nonces_pkey", "used_login_nonces_nonce_hash_length_check",
            // 사진: 용도 · 공개 여부 · 상태는 서버가 정한다
            "photos_purpose_check", "photos_visibility_check", "photos_visibility_by_purpose_check",
            "photos_club_by_visibility_check", "photos_status_check", "photos_used_by_status_check",
            "photos_size_check",
            // 약관 동의: 가입 때 서버가 현재 버전으로 한 번 넣는다
            "terms_agreements_pkey", "terms_agreements_type_check", "terms_agreements_user_type_version_key",
            // 외래 키: 서비스가 대상을 먼저 찾고(없으면 404), 상태 전환은 한 트랜잭션에서 함께 한다
            "login_methods_user_id_fkey",
            "clubs_school_id_fkey", "clubs_owner_membership_fkey", "clubs_default_join_role_fkey",
            "club_roles_club_id_fkey", "club_roles_member_fkey", "club_role_history_member_user_id_fkey",
            "club_role_permissions_role_id_fkey",
            "club_memberships_club_id_fkey", "club_memberships_user_id_fkey", "club_memberships_role_fkey",
            "membership_history_membership_fkey", "membership_history_actor_user_id_fkey",
            "membership_history_from_role_fkey", "membership_history_to_role_fkey",
            "login_sessions_user_id_fkey",
            "photos_owner_user_id_fkey", "photos_club_id_fkey",
            "terms_agreements_user_id_fkey", "users_profile_photo_id_fkey",
            "clubs_cover_photo_id_fkey", "club_genres_club_id_fkey",
            "notifications_user_id_fkey", "notifications_actor_user_id_fkey",
            "club_role_history_club_id_fkey", "club_role_history_actor_user_id_fkey",
            // 연습 공간 · 예약: 키는 서버가 만들고, 값 범위는 입력 검증 · 서비스가 먼저 막는다
            "resources_pkey", "resources_public_id_key", "resources_public_id_v7_check", "resources_club_id_id_key",
            "resources_club_id_fkey", "resources_kind_check", "resources_name_length_check",
            "resources_name_nfc_check", "resources_capacity_check", "resources_approval_mode_check",
            "resources_booking_window_check", "resources_max_hours_check",
            "reservations_pkey", "reservations_public_id_key", "reservations_public_id_v7_check",
            "reservations_club_id_id_key", "reservations_resource_fkey", "reservations_owner_membership_fkey",
            "reservations_created_by_fkey", "reservations_decided_by_fkey", "reservations_kind_check",
            "reservations_status_check", "reservations_returned_by_fkey", "reservations_returned_check",
            "reservations_owner_by_kind_check", "reservations_block_status_check",
            "reservations_period_check", "reservations_memo_length_check", "reservations_notice_agreed_check", "reservations_end_reason_check",
            "reservations_maintenance_check", "resources_hours_check", "resources_booking_open_weekday_check",
            "recurring_reservation_members_pkey", "recurring_reservation_members_recurrence_fkey",
            "recurring_reservation_members_membership_fkey",
            "reservation_participants_pkey", "reservation_participants_reservation_fkey",
            "reservation_participants_membership_fkey",
            "reservations_recurrence_fkey", "reservations_recurrence_kind_check",
            "recurring_reservations_pkey", "recurring_reservations_public_id_key",
            "recurring_reservations_public_id_v7_check", "recurring_reservations_club_id_id_key",
            "recurring_reservations_resource_fkey", "recurring_reservations_owner_membership_fkey",
            "recurring_reservations_created_by_fkey", "recurring_reservations_name_length_check",
            "recurring_reservations_name_nfc_check", "recurring_reservations_weekday_check",
            "recurring_reservations_hours_check", "recurring_reservations_period_check",
            // 알림 발송 상태 · 푸시 기기: 서버가 정한 값, 토큰 형식은 입력 검증이 먼저 막는다.
            // 같은 토큰은 한 기기에서만 오므로 두 세션이 같은 토큰을 동시에 등록하는 일은 없다
            "notifications_push_status_check",
            "push_devices_pkey", "push_devices_session_id_key", "push_devices_token_key",
            "push_devices_session_id_fkey", "push_devices_token_check", "push_devices_platform_check",
            // 게시판: 키는 서버가 만들고, 작성자 · 글 · 댓글은 서비스가 잠근 뒤 확인하며, 값은 입력 검증이 먼저 막는다.
            // 좋아요 기본 키는 ON CONFLICT DO NOTHING으로 쓴다
            "posts_pkey", "posts_public_id_key", "posts_public_id_v7_check", "posts_club_id_id_key",
            "posts_author_membership_fkey", "posts_deleted_by_fkey", "posts_kind_check",
            "posts_title_length_check", "posts_title_nfc_check", "posts_body_length_check", "posts_body_nfc_check",
            "posts_place_length_check", "posts_notice_only_check", "posts_schedule_check",
            "posts_deleted_unpinned_check", "posts_deleted_by_check", "posts_category_fkey",
            "posts_category_post_only_check", "post_categories_pkey", "post_categories_public_id_key",
            "post_categories_public_id_v7_check", "post_categories_club_id_id_key", "post_categories_club_id_fkey",
            "post_categories_name_length_check", "post_categories_name_nfc_check",
            "post_comments_pkey", "post_comments_public_id_key", "post_comments_public_id_v7_check",
            "post_comments_post_id_id_key", "post_comments_club_id_id_key", "post_comments_post_fkey",
            "post_comments_parent_fkey", "post_comments_author_membership_fkey", "post_comments_deleted_by_fkey",
            "post_comments_body_length_check", "post_comments_body_nfc_check", "post_comments_deleted_by_check",
            "post_likes_pkey", "post_likes_post_fkey", "post_likes_membership_fkey",
            "post_comment_likes_pkey", "post_comment_likes_comment_fkey", "post_comment_likes_membership_fkey",
            // 글 사진 · 동아리 프로필 사진 (V19): 같은 동아리 사진만 PhotoService.use가 붙이고, 장수는 입력 검증이 먼저 막는다
            "post_photos_pkey", "post_photos_position_key", "post_photos_post_fkey", "post_photos_photo_fkey",
            "post_photos_position_check", "club_memberships_profile_photo_fkey",
            // 사용 후 기록 (V22): 예약 행을 잠근 뒤 쓰고, 사진은 PhotoService.use가 붙이며, 길이 · 장수는 입력 검증이 먼저 막는다
            "reservation_returns_pkey", "reservation_returns_club_reservation_key",
            "reservation_returns_reservation_fkey", "reservation_returns_confirmed_by_fkey",
            "reservation_returns_confirmed_check",
            "reservation_return_photos_pkey", "reservation_return_photos_position_key",
            "reservation_return_photos_return_fkey", "reservation_return_photos_photo_fkey",
            "reservation_return_photos_position_check", "reservation_return_photos_photo_id_key",
            // 서비스 관리자: 운영 절차로만 넣는다
            "service_admins_pkey", "service_admins_user_id_fkey", "service_admins_granted_by_fkey",
            // 관리 기록 · 지표 (V33): 서버가 만든 값만 들어가고, 이유는 입력 검증이 먼저 막는다
            "admin_actions_pkey", "admin_actions_admin_fkey", "admin_actions_subject_fkey", "admin_actions_club_fkey",
            "admin_actions_previous_fkey", "admin_actions_action_check", "admin_actions_fields_check",
            "admin_actions_reason_check", "event_view_stats_pkey", "event_view_stats_event_fkey",
            "event_view_stats_count_check", "weekly_metrics_pkey", "weekly_metrics_monday_check",
            "weekly_metrics_metric_check", "weekly_metrics_value_check",
            // 서비스 공지 (V28): 키는 서버가 만들고, 값은 입력 검증 · 서비스가 먼저 막는다
            "service_notices_pkey", "service_notices_public_id_key", "service_notices_public_id_v7_check",
            "service_notices_written_by_fkey", "service_notices_removed_by_fkey",
            "service_notices_title_length_check", "service_notices_body_length_check",
            "service_notices_text_nfc_check", "service_notices_important_locked_check", "service_notices_removed_check",
            "service_notice_revisions_pkey", "service_notice_revisions_notice_fkey",
            "service_notice_revisions_replaced_by_fkey",
            // 행사 · 검수: 키는 서버가 만들고, 행사 행을 잠근 뒤 확인하며, 값은 입력 검증 · 서비스가 먼저 막는다.
            // 검수 대기는 행사 행 잠금 안에서 하나만 만든다
            "events_pkey", "events_public_id_key", "events_public_id_v7_check", "events_created_by_fkey",
            "events_host_club_fkey", "events_status_check", "events_canceled_check", "events_published_check",
            "events_version_check", "events_kind_check", "events_kinds_check", "events_source_details_check", "events_weekly_check", "events_title_length_check", "events_period_check",
            "events_region_check", "events_place_length_check", "events_apply_method_check", "events_apply_check",
            "events_text_nfc_check", "events_description_length_check",
            "event_revisions_pkey", "event_revisions_public_id_key", "event_revisions_public_id_v7_check",
            "event_revisions_event_id_fkey", "event_revisions_submitted_by_fkey", "event_revisions_reviewed_by_fkey",
            "event_revisions_kind_check", "event_revisions_status_check", "event_revisions_version_check",
            "event_revisions_fields_check", "event_revisions_reviewed_check", "event_revisions_reject_reason_check",
            "event_revisions_one_review_idx",
            "event_genres_pkey", "event_genres_event_id_fkey", "event_genres_genre_check",
            "event_photos_pkey", "event_photos_position_key", "event_photos_event_id_fkey",
            "event_photos_photo_id_fkey", "event_photos_position_check",
            // 행사 목록 · 좋아요 · 댓글 (V17): 길이는 서비스가 먼저 400, 부모 댓글은 서비스가 먼저 본다
            "events_length_check", "events_time_known_check", "events_collected_check", "events_collected_text_check",
            "event_applied_marks_pkey", "event_applied_marks_event_fkey", "event_applied_marks_user_fkey",
            // 알림 종류: 값은 enum이고 ON CONFLICT로 쓴다
            "notification_choices_pkey", "notification_choices_user_fkey",
            "event_scraps_pkey", "event_scraps_event_fkey", "event_scraps_user_fkey",
            "event_likes_pkey", "event_likes_event_fkey", "event_likes_user_fkey",
            "event_comments_public_id_key", "event_comments_public_id_v7_check", "event_comments_event_id_id_key",
            "event_comments_event_fkey", "event_comments_parent_fkey", "event_comments_author_fkey",
            "event_comments_body_length_check", "event_comments_body_nfc_check", "event_comments_pkey",
            "event_comment_likes_pkey", "event_comment_likes_comment_fkey", "event_comment_likes_user_fkey",
            // 행사 신청 (V18): 키는 서버가 만들고, 행사 행을 잠근 뒤 확인하며, 값은 입력 검증 · 서비스가 먼저 막는다.
            // 정원은 조건부 UPDATE가 지키고 count CHECK는 마지막 안전판
            "event_application_forms_pkey", "event_application_forms_event_fkey",
            "event_application_forms_questions_check", "event_application_forms_account_check",
            "event_ticket_types_pkey", "event_ticket_types_public_id_key", "event_ticket_types_public_id_v7_check",
            "event_ticket_types_event_id_id_key", "event_ticket_types_event_fkey", "event_ticket_types_position_check",
            "event_ticket_types_name_check", "event_ticket_types_price_check", "event_ticket_types_capacity_check",
            "event_ticket_types_count_check",
            "event_applications_pkey", "event_applications_public_id_key", "event_applications_public_id_v7_check",
            "event_applications_event_fkey", "event_applications_ticket_fkey", "event_applications_user_fkey",
            "event_applications_status_check", "event_applications_cancel_check", "event_applications_price_check",
            "event_applications_answers_check",
            "event_roster_exports_pkey", "event_roster_exports_event_fkey", "event_roster_exports_user_fkey",
            // 차단 (V25): ON CONFLICT DO NOTHING으로 쓰고 나 자신은 서비스가 먼저 막는다
            "user_blocks_pkey", "user_blocks_blocker_fkey", "user_blocks_blocked_fkey", "user_blocks_self_check",
            // 신고 · 이용 정지 (V25): 겹친 신고는 ON CONFLICT DO NOTHING, 정지는 회원 행을 잠근 뒤 확인한다
            "reports_pkey", "reports_public_id_key", "reports_public_id_v7_check", "reports_reporter_fkey",
            "reports_target_user_fkey", "reports_club_fkey", "reports_handled_by_fkey", "reports_target_type_check",
            "reports_reason_check", "reports_detail_check", "reports_status_check", "reports_handled_check",
            "reports_one_open_idx",
            "user_suspensions_pkey", "user_suspensions_public_id_key", "user_suspensions_public_id_v7_check",
            "user_suspensions_user_fkey", "user_suspensions_report_fkey", "user_suspensions_suspended_by_fkey",
            "user_suspensions_lifted_by_fkey", "user_suspensions_reason_check", "user_suspensions_period_check",
            "user_suspensions_lifted_check", "user_suspensions_one_open_idx");

    /** 유일 · 외래 키 · CHECK · 배타 제약 위반 (SQLState 23xxx 중 제약 이름이 있는 것) */
    private static final Set<String> CONSTRAINT_STATES = Set.of("23505", "23503", "23514", "23P01");

    private ConstraintErrorCodes() {
    }

    /** 위반한 제약. 유일 인덱스 위반이면 인덱스 이름이 constraint에 들어온다 */
    public record Violation(String sqlState, String constraint) {

        /** 표에 있으면 그 code, 없으면 빈 값 (→ 500) */
        public Optional<ErrorCode> errorCode() {
            return Optional.ofNullable(MAPPED.get(constraint));
        }
    }

    /**
     * 예외의 원인 사슬에서 PostgreSQL 제약 위반을 찾는다.
     * save · flush · SET CONSTRAINTS · 커밋 어디서 터져 무엇으로 감싸졌든 같은 결과가 나온다.
     */
    public static Optional<Violation> find(Throwable thrown) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = thrown; t != null && seen.add(t); t = t.getCause()) {
            if (t instanceof PSQLException psql && CONSTRAINT_STATES.contains(psql.getSQLState())) {
                ServerErrorMessage message = psql.getServerErrorMessage();
                if (message != null && message.getConstraint() != null) {
                    return Optional.of(new Violation(psql.getSQLState(), message.getConstraint()));
                }
            }
        }
        return Optional.empty();
    }
}
