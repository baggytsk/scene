-- 행사 신청 (FN-10 · FN-49). 행사 안 표라 (event_id, …)로 묶는다.
-- 신청 · 본인 취소는 행사 행 FOR SHARE, 양식 저장 · 행사 취소 · 지우기는 행사 행 FOR UPDATE를 먼저 잡는다

-- 신청 양식 (행사와 1:1). 질문 모양 · 개수는 서비스가 본다
CREATE TABLE event_application_forms (
    event_id            bigint      PRIMARY KEY,
    -- 신청 마감 (선택). 비면 행사 시작이 마감. 판정은 늘 min(closes_at, 행사 시작)
    closes_at           timestamptz,
    collect_contact     boolean     NOT NULL DEFAULT false,
    collect_affiliation boolean     NOT NULL DEFAULT false,
    -- [{id, label, kind: SHORT · CHOICE, options: [..], required}]
    questions           jsonb       NOT NULL DEFAULT '[]',
    bank_name           varchar(20),
    account_number      varchar(30),
    account_holder      varchar(30),
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_application_forms_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_application_forms_questions_check CHECK (jsonb_typeof(questions) = 'array'),
    -- 계좌는 셋 다 있거나 셋 다 없다
    CONSTRAINT event_application_forms_account_check CHECK (
        (bank_name IS NULL) = (account_number IS NULL) AND (bank_name IS NULL) = (account_holder IS NULL))
);

-- 신청 종류 (일반 · 학생 · 배틀 참가 …). 순서는 저장 때마다 서비스가 0부터 다시 매긴다
CREATE TABLE event_ticket_types (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id     uuid        NOT NULL DEFAULT uuidv7(),
    event_id      bigint      NOT NULL,
    position      smallint    NOT NULL,
    name          varchar(30) NOT NULL,
    price         int         NOT NULL,
    -- 비면 무제한
    capacity      int,
    -- 신청 중 수. 정원은 조건부 UPDATE가 지키고, 이 CHECK는 마지막 안전판
    applied_count int         NOT NULL DEFAULT 0,
    -- 신청 기록이 있는 종류를 양식에서 뺀 시각 (기록이 없으면 행을 지운다)
    deleted_at    timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_ticket_types_public_id_key UNIQUE (public_id),
    CONSTRAINT event_ticket_types_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    -- 신청 → 종류 복합 외래 키의 대상 (다른 행사의 종류가 붙지 않게)
    CONSTRAINT event_ticket_types_event_id_id_key UNIQUE (event_id, id),
    CONSTRAINT event_ticket_types_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_ticket_types_position_check CHECK (position >= 0),
    CONSTRAINT event_ticket_types_name_check CHECK (char_length(name) BETWEEN 1 AND 30 AND name IS NFC NORMALIZED),
    CONSTRAINT event_ticket_types_price_check CHECK (price BETWEEN 0 AND 10000000),
    CONSTRAINT event_ticket_types_capacity_check CHECK (capacity IS NULL OR capacity >= 1),
    CONSTRAINT event_ticket_types_count_check CHECK (
        applied_count >= 0 AND (capacity IS NULL OR capacity >= applied_count))
);

-- 신청. 실명은 복사하지 않는다 (명단을 열 때 users.real_name). 개인 정보 칸은 행사가 끝나고 30일 뒤 비운다
CREATE TABLE event_applications (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id       uuid        NOT NULL DEFAULT uuidv7(),
    event_id        bigint      NOT NULL,
    ticket_type_id  bigint      NOT NULL,
    user_id         bigint      NOT NULL,
    status          varchar(10) NOT NULL DEFAULT 'APPLIED',
    cancel_reason   varchar(10),
    -- 신청 때 가격
    price           int         NOT NULL,
    contact         varchar(30),
    affiliation     varchar(50),
    depositor_name  varchar(30),
    -- {질문 id: 답}
    answers         jsonb,
    -- 동의한 제3자 제공 문구 판 (서버 상수)
    consent_version varchar(10) NOT NULL,
    applied_at      timestamptz NOT NULL,
    canceled_at     timestamptz,
    purged_at       timestamptz,

    CONSTRAINT event_applications_public_id_key UNIQUE (public_id),
    CONSTRAINT event_applications_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT event_applications_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_applications_ticket_fkey
        FOREIGN KEY (event_id, ticket_type_id) REFERENCES event_ticket_types (event_id, id),
    CONSTRAINT event_applications_user_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT event_applications_status_check CHECK (status IN ('APPLIED', 'CANCELED')),
    CONSTRAINT event_applications_cancel_check CHECK (
        (status = 'CANCELED') = (cancel_reason IS NOT NULL)
        AND (status = 'CANCELED') = (canceled_at IS NOT NULL)
        AND (cancel_reason IS NULL OR cancel_reason IN ('SELF', 'WITHDRAWAL', 'SUSPENSION'))),
    CONSTRAINT event_applications_price_check CHECK (price BETWEEN 0 AND 10000000),
    CONSTRAINT event_applications_answers_check CHECK (answers IS NULL OR jsonb_typeof(answers) = 'object')
);

-- 한 사람 한 신청 (취소 뒤 다시 신청하면 새 행)
CREATE UNIQUE INDEX event_applications_one_applied_idx ON event_applications (event_id, user_id)
    WHERE status = 'APPLIED';
-- 내가 신청한 행사 · 명단 · 파기 대상
CREATE INDEX event_applications_user_idx ON event_applications (user_id, applied_at DESC);
CREATE INDEX event_applications_event_idx ON event_applications (event_id, applied_at);
CREATE INDEX event_applications_unpurged_idx ON event_applications (event_id) WHERE purged_at IS NULL;

-- 명단 내보내기 기록. 지우지 않는다
CREATE TABLE event_roster_exports (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id            bigint      NOT NULL,
    exported_by_user_id bigint      NOT NULL,
    row_count           int         NOT NULL,
    created_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_roster_exports_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_roster_exports_user_fkey FOREIGN KEY (exported_by_user_id) REFERENCES users (id)
);

CREATE INDEX event_roster_exports_event_idx ON event_roster_exports (event_id, created_at);
