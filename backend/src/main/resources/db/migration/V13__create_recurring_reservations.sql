-- 정기 예약: 매주 같은 요일 · 시각. 회차는 reservations 행으로 펼쳐 넣는다 (확정끼리 겹침은 reservations_no_overlap이 막는다)
CREATE TABLE recurring_reservations (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid         NOT NULL DEFAULT uuidv7(),
    club_id            bigint       NOT NULL,
    resource_id        bigint       NOT NULL,
    owner_user_id      bigint       NOT NULL,
    created_by_user_id bigint       NOT NULL,
    name               varchar(30)  NOT NULL,
    weekday            smallint     NOT NULL,
    start_hour         smallint     NOT NULL,
    end_hour           smallint     NOT NULL,
    starts_on          date         NOT NULL,
    ends_on            date         NOT NULL,
    canceled_at        timestamptz,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT recurring_reservations_public_id_key UNIQUE (public_id),
    CONSTRAINT recurring_reservations_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT recurring_reservations_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT recurring_reservations_resource_fkey
        FOREIGN KEY (club_id, resource_id) REFERENCES resources (club_id, id),
    CONSTRAINT recurring_reservations_owner_membership_fkey
        FOREIGN KEY (club_id, owner_user_id) REFERENCES club_memberships (club_id, user_id),
    CONSTRAINT recurring_reservations_created_by_fkey FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT recurring_reservations_name_length_check CHECK (char_length(name) BETWEEN 1 AND 30),
    CONSTRAINT recurring_reservations_name_nfc_check CHECK (name IS NFC NORMALIZED),
    -- 1(월) ~ 7(일)
    CONSTRAINT recurring_reservations_weekday_check CHECK (weekday BETWEEN 1 AND 7),
    -- 같은 날 안, 서울 기준 정시. 24는 다음 날 0시
    CONSTRAINT recurring_reservations_hours_check CHECK (0 <= start_hour AND start_hour < end_hour AND end_hour <= 24),
    CONSTRAINT recurring_reservations_period_check CHECK (starts_on <= ends_on)
);

CREATE INDEX recurring_reservations_club_idx ON recurring_reservations (club_id, ends_on) WHERE canceled_at IS NULL;
CREATE INDEX recurring_reservations_owner_idx ON recurring_reservations (owner_user_id);

ALTER TABLE reservations
    ADD CONSTRAINT reservations_recurrence_fkey
        FOREIGN KEY (club_id, recurrence_id) REFERENCES recurring_reservations (club_id, id),
    -- 정기 회차는 일반 예약만
    ADD CONSTRAINT reservations_recurrence_kind_check CHECK (recurrence_id IS NULL OR kind = 'RESERVATION'),
    DROP CONSTRAINT reservations_end_reason_check,
    ADD CONSTRAINT reservations_end_reason_check CHECK (
        (status IN ('REJECTED', 'CANCELED')) = (end_reason IS NOT NULL)
        AND (end_reason IS NULL OR end_reason IN (
            'REJECTED_BY_APPROVER', 'OVERLAPPED', 'EXPIRED', 'CANCELED_BY_OWNER', 'CANCELED_BY_APPROVER',
            'BLOCKED', 'RESOURCE_DELETED', 'MEMBER_LEFT', 'CLUB_DELETED', 'RECURRENCE_CHANGED')));

CREATE INDEX reservations_recurrence_idx ON reservations (recurrence_id, starts_at) WHERE recurrence_id IS NOT NULL;
