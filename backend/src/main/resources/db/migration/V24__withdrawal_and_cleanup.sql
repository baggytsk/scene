-- 회원 탈퇴(신청 30일 뒤 완료) · 보유 기간이 지난 정보 정리

ALTER TABLE users
    ADD COLUMN withdrawal_requested_at timestamptz,
    -- 탈퇴를 마칠 때 내 글 · 댓글 · 지난 개인 행사도 지울지 (신청 화면에서 고름)
    ADD COLUMN delete_posts_on_withdrawal boolean NOT NULL DEFAULT false,
    -- 신청 시각이 없으면 30일을 셀 수 없어 영영 지워지지 않는다
    ADD CONSTRAINT users_withdrawal_requested_check
        CHECK ((status = 'WITHDRAWAL_PENDING') = (withdrawal_requested_at IS NOT NULL));

CREATE INDEX users_withdrawal_requested_idx ON users (withdrawal_requested_at) WHERE status = 'WITHDRAWAL_PENDING';

ALTER TABLE login_sessions DROP CONSTRAINT login_sessions_revoke_reason_check;
ALTER TABLE login_sessions
    ADD CONSTRAINT login_sessions_revoke_reason_check
        CHECK (revoke_reason IN ('LOGOUT', 'REUSE_DETECTED', 'KEY_ROTATED', 'WITHDRAWAL'));

-- 저장소의 파일을 모두 지운 시각. 행은 글 · 행사 행이 가리켜서 남긴다
ALTER TABLE photos ADD COLUMN files_deleted_at timestamptz;

CREATE INDEX photos_files_to_delete_idx ON photos (id) WHERE status = 'DELETED' AND files_deleted_at IS NULL;
