-- 로그인 세션 (ADR-008). 한 행 = 기기 하나의 로그인.
-- Access 토큰은 sid(public_id)로 이 행을 가리키고, 요청마다 끊겼는지 확인한다.
-- Refresh 토큰은 '<public_id>.<무작위 32바이트>'이고, 이 행에 무작위 부분의 SHA-256만 현재 · 직전 두 개를 둔다.
-- 회전은 이 행을 잠그고 이 행만 바꾼다 (회전마다 행을 더하지 않는다).
CREATE TABLE login_sessions (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id             uuid        NOT NULL DEFAULT uuidv7(),
    user_id               bigint      NOT NULL,
    client                varchar(10) NOT NULL,
    refresh_hash          bytea       NOT NULL,
    previous_refresh_hash bytea,
    refreshed_at          timestamptz NOT NULL,
    refresh_expires_at    timestamptz NOT NULL,
    expires_at            timestamptz NOT NULL,
    revoked_at            timestamptz,
    revoke_reason         varchar(20),
    created_at            timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT login_sessions_public_id_key UNIQUE (public_id),
    CONSTRAINT login_sessions_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT login_sessions_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT login_sessions_client_check CHECK (client IN ('WEB', 'APP')),
    CONSTRAINT login_sessions_refresh_hash_length_check CHECK (octet_length(refresh_hash) = 32),
    CONSTRAINT login_sessions_previous_refresh_hash_length_check
        CHECK (octet_length(previous_refresh_hash) = 32),
    CONSTRAINT login_sessions_revoke_reason_check
        CHECK (revoke_reason IN ('LOGOUT', 'REUSE_DETECTED', 'KEY_ROTATED')),
    -- 끊긴 시각과 사유는 함께 있거나 함께 없다
    CONSTRAINT login_sessions_revoked_check CHECK ((revoked_at IS NULL) = (revoke_reason IS NULL)),
    -- Refresh는 세션 절대 수명을 넘지 않는다
    CONSTRAINT login_sessions_expiry_check CHECK (refresh_expires_at <= expires_at)
);

-- 회원의 살아 있는 세션을 모두 끊을 때.
-- users 행은 지우지 않으므로(탈퇴는 익명화) 외래 키 검사용 전체 인덱스는 두지 않는다
CREATE INDEX login_sessions_user_active_idx ON login_sessions (user_id) WHERE revoked_at IS NULL;
