-- 회원 차단 (FN-7). 차단한 사람 화면에서만 상대의 글 · 댓글이 빠지고, 상대에게 알리지 않는다.
CREATE TABLE user_blocks (
    blocker_user_id bigint      NOT NULL,
    blocked_user_id bigint      NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT user_blocks_pkey PRIMARY KEY (blocker_user_id, blocked_user_id),
    CONSTRAINT user_blocks_blocker_fkey FOREIGN KEY (blocker_user_id) REFERENCES users (id),
    CONSTRAINT user_blocks_blocked_fkey FOREIGN KEY (blocked_user_id) REFERENCES users (id),
    CONSTRAINT user_blocks_self_check CHECK (blocker_user_id <> blocked_user_id)
);

-- 탈퇴할 때 나를 차단한 행 지우기
CREATE INDEX user_blocks_blocked_idx ON user_blocks (blocked_user_id);

-- 신고 (FN-7). 대상은 외래 키 없이 종류 + 내부 ID로 가리킨다.
-- 신고 순간의 글자 · 사진을 사본으로 둔다: 작성자가 지우거나 고쳐도 판단할 수 있게.
-- 행은 처리 뒤 90일, 처리하지 않았어도 접수 뒤 180일이면 지운다 (ReportCleanupJob)
CREATE TABLE reports (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid         NOT NULL DEFAULT uuidv7(),
    reporter_user_id   bigint       NOT NULL,
    target_type        varchar(20)  NOT NULL,
    target_id          bigint       NOT NULL,
    -- 신고할 때의 작성자 (동아리는 소유자)
    target_user_id     bigint       NOT NULL,
    -- 동아리 안의 것이면 그 동아리. 회원은 부원 목록에서 신고했을 때
    club_id            bigint,
    reason             varchar(20)  NOT NULL,
    detail             varchar(500),
    snapshot_text      text         NOT NULL,
    snapshot_photo_ids bigint[]     NOT NULL DEFAULT '{}',
    status             varchar(10)  NOT NULL DEFAULT 'OPEN',
    content_removed    boolean      NOT NULL DEFAULT false,
    handled_by_user_id bigint,
    handled_at         timestamptz,
    created_at         timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT reports_public_id_key UNIQUE (public_id),
    CONSTRAINT reports_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT reports_reporter_fkey FOREIGN KEY (reporter_user_id) REFERENCES users (id),
    CONSTRAINT reports_target_user_fkey FOREIGN KEY (target_user_id) REFERENCES users (id),
    CONSTRAINT reports_club_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT reports_handled_by_fkey FOREIGN KEY (handled_by_user_id) REFERENCES users (id),
    CONSTRAINT reports_target_type_check
        CHECK (target_type IN ('POST', 'POST_COMMENT', 'EVENT', 'EVENT_COMMENT', 'CLUB', 'USER')),
    CONSTRAINT reports_reason_check
        CHECK (reason IN ('SPAM', 'ABUSE', 'SEXUAL', 'IMPERSONATION', 'PRIVACY', 'FRAUD', 'OTHER')),
    CONSTRAINT reports_detail_check CHECK (reason <> 'OTHER' OR detail IS NOT NULL),
    CONSTRAINT reports_status_check CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
    CONSTRAINT reports_handled_check CHECK (
        (status = 'OPEN') = (handled_at IS NULL)
        AND (handled_at IS NULL) = (handled_by_user_id IS NULL)
        AND (NOT content_removed OR status = 'RESOLVED'))
);

-- 처리한 뒤 내용이 다시 나빠지면 또 신고할 수 있게 열린 신고에만
CREATE UNIQUE INDEX reports_one_open_idx ON reports (reporter_user_id, target_type, target_id) WHERE status = 'OPEN';
CREATE INDEX reports_target_idx ON reports (target_type, target_id);
CREATE INDEX reports_target_user_idx ON reports (target_user_id);

-- 이용 정지. 지금 정지인지는 users.status가 정하고, 여기는 기간 · 사유 · 이력
CREATE TABLE user_suspensions (
    id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id            uuid        NOT NULL DEFAULT uuidv7(),
    user_id              bigint      NOT NULL,
    reason               varchar(20) NOT NULL,
    starts_at            timestamptz NOT NULL,
    -- 영구면 비움
    ends_at              timestamptz,
    report_id            bigint,
    suspended_by_user_id bigint      NOT NULL,
    lifted_at            timestamptz,
    -- 기간이 끝나 저절로 풀렸으면 비움
    lifted_by_user_id    bigint,

    CONSTRAINT user_suspensions_public_id_key UNIQUE (public_id),
    CONSTRAINT user_suspensions_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT user_suspensions_user_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT user_suspensions_report_fkey FOREIGN KEY (report_id) REFERENCES reports (id) ON DELETE SET NULL,
    CONSTRAINT user_suspensions_suspended_by_fkey FOREIGN KEY (suspended_by_user_id) REFERENCES users (id),
    CONSTRAINT user_suspensions_lifted_by_fkey FOREIGN KEY (lifted_by_user_id) REFERENCES users (id),
    CONSTRAINT user_suspensions_reason_check
        CHECK (reason IN ('SPAM', 'ABUSE', 'SEXUAL', 'IMPERSONATION', 'PRIVACY', 'FRAUD', 'OTHER')),
    CONSTRAINT user_suspensions_period_check CHECK (ends_at > starts_at),
    CONSTRAINT user_suspensions_lifted_check CHECK (lifted_by_user_id IS NULL OR lifted_at IS NOT NULL)
);

CREATE UNIQUE INDEX user_suspensions_one_open_idx ON user_suspensions (user_id) WHERE lifted_at IS NULL;
CREATE INDEX user_suspensions_report_idx ON user_suspensions (report_id);

ALTER TABLE login_sessions DROP CONSTRAINT login_sessions_revoke_reason_check;
ALTER TABLE login_sessions
    ADD CONSTRAINT login_sessions_revoke_reason_check
        CHECK (revoke_reason IN ('LOGOUT', 'REUSE_DETECTED', 'KEY_ROTATED', 'WITHDRAWAL', 'SUSPENSION'));
