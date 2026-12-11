-- 알림함 (FN-6). 상태를 바꾸는 트랜잭션 안에서 함께 쓰고, 보내기(푸시)는 이 행을 읽어 따로 한다.
-- 대상은 종류가 여럿이라 외래 키 없이 (target_type, target_id)로 가리킨다. 본문은 저장하지 않고 읽을 때 만든다.
-- 같은 알림은 dedupe_key로 한 번만: {종류}:{대상 종류}:{대상 id}:{주체 회원 id 또는 -}:{받는 사람 id}:{기준 시각}
CREATE TABLE notifications (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id     uuid         NOT NULL DEFAULT uuidv7(),
    user_id       bigint       NOT NULL,
    type          varchar(40)  NOT NULL,
    target_type   varchar(20)  NOT NULL,
    target_id     bigint       NOT NULL,
    actor_user_id bigint,
    dedupe_key    varchar(200) NOT NULL,
    read_at       timestamptz,
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT notifications_public_id_key UNIQUE (public_id),
    CONSTRAINT notifications_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT notifications_dedupe_key_key UNIQUE (dedupe_key),
    CONSTRAINT notifications_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT notifications_actor_user_id_fkey FOREIGN KEY (actor_user_id) REFERENCES users (id)
);

-- 알림함 목록 · 90일 정리
CREATE INDEX notifications_user_created_idx ON notifications (user_id, created_at DESC);
