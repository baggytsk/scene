-- 배타 제약에서 bigint(공간 ID)를 = 로 비교하려고 쓴다
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- 연습 공간 · 물품 (FN-3 · FN-4). 동아리 안 표. 지우면 deleted_at을 채우고 행은 남긴다 (지난 예약이 가리킨다).
CREATE TABLE resources (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id             uuid         NOT NULL DEFAULT uuidv7(),
    club_id               bigint       NOT NULL,
    kind                  varchar(10)  NOT NULL,
    name                  varchar(30)  NOT NULL,
    notice                varchar(500),
    capacity              integer,
    approval_mode         varchar(10)  NOT NULL DEFAULT 'APPROVAL',
    booking_window_days   integer      NOT NULL DEFAULT 14,
    max_hours             integer,
    return_record_enabled boolean      NOT NULL DEFAULT false,
    deleted_at            timestamptz,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT resources_public_id_key UNIQUE (public_id),
    CONSTRAINT resources_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT resources_club_id_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    -- 복합 외래 키 (club_id, resource_id)의 대상
    CONSTRAINT resources_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT resources_kind_check CHECK (kind IN ('SPACE', 'ITEM')),
    CONSTRAINT resources_name_length_check CHECK (char_length(name) BETWEEN 1 AND 30),
    CONSTRAINT resources_name_nfc_check CHECK (name IS NFC NORMALIZED),
    CONSTRAINT resources_capacity_check CHECK (capacity BETWEEN 1 AND 999),
    CONSTRAINT resources_approval_mode_check CHECK (approval_mode IN ('APPROVAL', 'AUTO')),
    CONSTRAINT resources_booking_window_check CHECK (booking_window_days BETWEEN 1 AND 90),
    CONSTRAINT resources_max_hours_check CHECK (max_hours BETWEEN 1 AND 24)
);

-- 동아리 안 살아 있는 공간끼리 이름 중복 금지. 지운 공간 이름은 다시 쓸 수 있다
CREATE UNIQUE INDEX resources_club_name_key ON resources (club_id, lower(name COLLATE "C")) WHERE deleted_at IS NULL;

-- 예약 · 차단 시간 · 정기 회차 (FN-3 · FN-13, ADR-009). 확정끼리는 같은 공간에서 시간이 겹치지 않는다.
CREATE TABLE reservations (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid         NOT NULL DEFAULT uuidv7(),
    club_id            bigint       NOT NULL,
    resource_id        bigint       NOT NULL,
    kind               varchar(15)  NOT NULL,
    status             varchar(10)  NOT NULL,
    owner_user_id      bigint,
    created_by_user_id bigint       NOT NULL,
    starts_at          timestamptz  NOT NULL,
    ends_at            timestamptz  NOT NULL,
    memo               varchar(100),
    recurrence_id      bigint,
    end_reason         varchar(25),
    decided_by_user_id bigint,
    decided_at         timestamptz,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT reservations_public_id_key UNIQUE (public_id),
    CONSTRAINT reservations_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT reservations_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT reservations_resource_fkey FOREIGN KEY (club_id, resource_id) REFERENCES resources (club_id, id),
    -- 담당자는 그 동아리 멤버십이 있는 사람만 (동아리 간 격리)
    CONSTRAINT reservations_owner_membership_fkey
        FOREIGN KEY (club_id, owner_user_id) REFERENCES club_memberships (club_id, user_id),
    CONSTRAINT reservations_created_by_fkey FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT reservations_decided_by_fkey FOREIGN KEY (decided_by_user_id) REFERENCES users (id),
    CONSTRAINT reservations_kind_check CHECK (kind IN ('RESERVATION', 'BLOCK')),
    CONSTRAINT reservations_status_check CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED', 'CANCELED')),
    -- 차단 시간은 담당자가 없고, 대기 · 거절 상태가 없다
    CONSTRAINT reservations_owner_by_kind_check CHECK ((kind = 'BLOCK') = (owner_user_id IS NULL)),
    CONSTRAINT reservations_block_status_check CHECK (kind = 'RESERVATION' OR status IN ('CONFIRMED', 'CANCELED')),
    CONSTRAINT reservations_period_check CHECK (starts_at < ends_at),
    CONSTRAINT reservations_memo_length_check CHECK (char_length(memo) <= 100),
    CONSTRAINT reservations_end_reason_check CHECK (
        (status IN ('REJECTED', 'CANCELED')) = (end_reason IS NOT NULL)
        AND (end_reason IS NULL OR end_reason IN (
            'REJECTED_BY_APPROVER', 'OVERLAPPED', 'EXPIRED', 'CANCELED_BY_OWNER', 'CANCELED_BY_APPROVER',
            'BLOCKED', 'RESOURCE_DELETED', 'MEMBER_LEFT', 'CLUB_DELETED'))),
    -- 확정(예약 · 차단 · 정기 회차)끼리 같은 공간에서 시간이 겹치지 않는다. 반열린 구간이라 10~11시와 11~12시는 괜찮다
    CONSTRAINT reservations_no_overlap EXCLUDE USING gist (
        resource_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&) WHERE (status = 'CONFIRMED')
);

-- 시간표 · 겹침 조회의 대기 예약 (확정은 배타 제약 인덱스가 맡는다)
CREATE INDEX reservations_resource_starts_idx ON reservations (resource_id, starts_at);
CREATE INDEX reservations_club_pending_idx ON reservations (club_id, starts_at) WHERE status = 'PENDING';
CREATE INDEX reservations_owner_starts_idx ON reservations (owner_user_id, starts_at);

-- 함께하는 사람 (FN-3). 같은 동아리 멤버십이 있는 사람만
CREATE TABLE reservation_participants (
    club_id        bigint      NOT NULL,
    reservation_id bigint      NOT NULL,
    user_id        bigint      NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT reservation_participants_pkey PRIMARY KEY (reservation_id, user_id),
    CONSTRAINT reservation_participants_reservation_fkey
        FOREIGN KEY (club_id, reservation_id) REFERENCES reservations (club_id, id),
    CONSTRAINT reservation_participants_membership_fkey
        FOREIGN KEY (club_id, user_id) REFERENCES club_memberships (club_id, user_id)
);

CREATE INDEX reservation_participants_user_idx ON reservation_participants (user_id);
