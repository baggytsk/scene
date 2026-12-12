-- 알림 설정 (FN-34). 끄면 푸시만 가지 않고 알림함에는 쌓인다
ALTER TABLE users ADD COLUMN push_enabled boolean NOT NULL DEFAULT true;

-- 푸시 보낼 상태. 이미 있던 알림은 보내지 않는다(SKIPPED로 더한 뒤 기본값을 WAITING으로)
ALTER TABLE notifications ADD COLUMN push_status varchar(10) NOT NULL DEFAULT 'SKIPPED';
ALTER TABLE notifications ALTER COLUMN push_status SET DEFAULT 'WAITING';
ALTER TABLE notifications ADD CONSTRAINT notifications_push_status_check
    CHECK (push_status IN ('WAITING', 'SENT', 'SKIPPED', 'FAILED'));

-- 발송 작업이 기다리는 알림만 읽는다
CREATE INDEX notifications_push_waiting_idx ON notifications (id) WHERE push_status = 'WAITING';

-- 푸시 받을 기기. 로그인 한 번 = 기기 하나, 회원은 세션으로 안다.
-- 보낼 때는 살아 있는 세션의 기기만 고르고, 끊긴 세션의 행은 정리 작업이 지운다
CREATE TABLE push_devices (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id bigint       NOT NULL,
    token      varchar(200) NOT NULL,
    platform   varchar(10)  NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT push_devices_session_id_key UNIQUE (session_id),
    CONSTRAINT push_devices_token_key UNIQUE (token),
    CONSTRAINT push_devices_session_id_fkey FOREIGN KEY (session_id) REFERENCES login_sessions (id) ON DELETE CASCADE,
    CONSTRAINT push_devices_token_check CHECK (token LIKE 'ExponentPushToken[%]'),
    CONSTRAINT push_devices_platform_check CHECK (platform IN ('IOS', 'ANDROID'))
);

-- 예약 10분 전 알림이 시작 · 종료 시각으로 확정 예약을 찾는다
CREATE INDEX reservations_confirmed_starts_idx ON reservations (starts_at) WHERE status = 'CONFIRMED';
CREATE INDEX reservations_confirmed_ends_idx ON reservations (ends_at) WHERE status = 'CONFIRMED';
