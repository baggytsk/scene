-- 서비스 관리자 (FN-51). 권한은 회원이 활동 상태일 때만 든다 (요청마다 회원 상태와 함께 읽는다).
-- 첫 사람은 운영 절차로 넣는다 (넣은 사람 없음).
CREATE TABLE service_admins (
    user_id            bigint      NOT NULL,
    granted_by_user_id bigint,
    created_at         timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT service_admins_pkey PRIMARY KEY (user_id),
    CONSTRAINT service_admins_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT service_admins_granted_by_fkey FOREIGN KEY (granted_by_user_id) REFERENCES users (id)
);

-- 행사 (FN-9). 전체 공개 표라 동아리 안 표가 아니다. 주최 동아리는 선택이다.
-- 일시 · 장소 · 신청 방식 · 외부 링크(검수 대상 8칸)는 공개본이다. 승인된 행사에서는 수정본 승인으로만 바뀐다.
CREATE TABLE events (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid          NOT NULL DEFAULT uuidv7(),
    created_by_user_id bigint        NOT NULL,
    host_club_id       bigint,
    status             varchar(10)   NOT NULL,
    -- 고칠 때마다 오르는 편집 판. 두 사람이 같은 판을 고치면 나중 것을 거부한다
    version            int           NOT NULL DEFAULT 1,
    kind               varchar(15)   NOT NULL,
    title              varchar(100)  NOT NULL,
    starts_at          timestamptz   NOT NULL,
    ends_at            timestamptz   NOT NULL,
    region             varchar(10)   NOT NULL,
    place_name         varchar(100)  NOT NULL,
    address            varchar(200)  NOT NULL,
    paid               boolean       NOT NULL,
    apply_method       varchar(10)   NOT NULL,
    onsite_also        boolean       NOT NULL DEFAULT false,
    external_url       varchar(500),
    description        text,
    eligibility        varchar(1000),
    notes              varchar(1000),
    instagram_url      varchar(300),
    lineup             varchar(1000),
    published_at       timestamptz,
    canceled_at        timestamptz,
    deleted_at         timestamptz,
    created_at         timestamptz   NOT NULL DEFAULT now(),
    updated_at         timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT events_public_id_key UNIQUE (public_id),
    CONSTRAINT events_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT events_created_by_fkey FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT events_host_club_fkey FOREIGN KEY (host_club_id) REFERENCES clubs (id),
    CONSTRAINT events_status_check CHECK (status IN ('REVIEW', 'PUBLISHED', 'REJECTED', 'CANCELED')),
    CONSTRAINT events_canceled_check CHECK ((status = 'CANCELED') = (canceled_at IS NOT NULL)),
    CONSTRAINT events_published_check CHECK (status NOT IN ('PUBLISHED', 'CANCELED') OR published_at IS NOT NULL),
    CONSTRAINT events_version_check CHECK (version >= 1),
    CONSTRAINT events_kind_check CHECK (kind IN ('WORKSHOP', 'BATTLE', 'JAM', 'PERFORMANCE', 'PARTY', 'MEETUP')),
    CONSTRAINT events_title_length_check CHECK (char_length(title) BETWEEN 1 AND 100),
    CONSTRAINT events_period_check CHECK (ends_at > starts_at),
    CONSTRAINT events_region_check CHECK (region IN (
        'SEOUL', 'BUSAN', 'DAEGU', 'INCHEON', 'GWANGJU', 'DAEJEON', 'ULSAN', 'SEJONG', 'GYEONGGI',
        'GANGWON', 'CHUNGBUK', 'CHUNGNAM', 'JEONBUK', 'JEONNAM', 'GYEONGBUK', 'GYEONGNAM', 'JEJU')),
    CONSTRAINT events_place_length_check CHECK (char_length(place_name) BETWEEN 1 AND 100
        AND char_length(address) BETWEEN 1 AND 200),
    CONSTRAINT events_apply_method_check CHECK (apply_method IN ('IN_APP', 'EXTERNAL', 'ONSITE')),
    -- 외부 링크는 외부 신청일 때만, 그때는 필수. 현장 접수만인 행사에 '현장 접수도 가능'은 없다
    CONSTRAINT events_apply_check CHECK (
        (apply_method = 'EXTERNAL') = (external_url IS NOT NULL)
        AND NOT (apply_method = 'ONSITE' AND onsite_also)),
    CONSTRAINT events_text_nfc_check CHECK (
        title IS NFC NORMALIZED AND place_name IS NFC NORMALIZED AND address IS NFC NORMALIZED
        AND (description IS NULL OR description IS NFC NORMALIZED)
        AND (eligibility IS NULL OR eligibility IS NFC NORMALIZED)
        AND (notes IS NULL OR notes IS NFC NORMALIZED)
        AND (lineup IS NULL OR lineup IS NFC NORMALIZED)),
    CONSTRAINT events_description_length_check CHECK (char_length(description) BETWEEN 1 AND 5000)
);

-- 내가 연 개인 행사 · 동아리 행사 목록
CREATE INDEX events_creator_idx ON events (created_by_user_id, starts_at)
    WHERE deleted_at IS NULL AND host_club_id IS NULL;
CREATE INDEX events_host_club_idx ON events (host_club_id, starts_at) WHERE deleted_at IS NULL;

-- 검수 회차 (FN-51). 새 행사(NEW)는 검수 기록만, 승인된 행사의 수정본(CHANGE)은 검수 대상 8칸 전체를 담는다.
-- 승인 · 반려는 서비스 관리자가 본 판(version)일 때만.
CREATE TABLE event_revisions (
    id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id            uuid         NOT NULL DEFAULT uuidv7(),
    event_id             bigint       NOT NULL,
    kind                 varchar(10)  NOT NULL,
    status               varchar(10)  NOT NULL DEFAULT 'REVIEW',
    version              int          NOT NULL DEFAULT 1,
    submitted_by_user_id bigint       NOT NULL,
    starts_at            timestamptz,
    ends_at              timestamptz,
    region               varchar(10),
    place_name           varchar(100),
    address              varchar(200),
    apply_method         varchar(10),
    onsite_also          boolean,
    external_url         varchar(500),
    reviewed_by_user_id  bigint,
    reviewed_at          timestamptz,
    reject_reason        varchar(500),
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT event_revisions_public_id_key UNIQUE (public_id),
    CONSTRAINT event_revisions_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT event_revisions_event_id_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_revisions_submitted_by_fkey FOREIGN KEY (submitted_by_user_id) REFERENCES users (id),
    CONSTRAINT event_revisions_reviewed_by_fkey FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT event_revisions_kind_check CHECK (kind IN ('NEW', 'CHANGE')),
    CONSTRAINT event_revisions_status_check CHECK (status IN ('REVIEW', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT event_revisions_version_check CHECK (version >= 1),
    -- 수정본만 8칸을 담는다 (외부 링크는 신청 방식에 따라)
    CONSTRAINT event_revisions_fields_check CHECK (CASE kind
        WHEN 'NEW' THEN starts_at IS NULL AND ends_at IS NULL AND region IS NULL AND place_name IS NULL
            AND address IS NULL AND apply_method IS NULL AND onsite_also IS NULL AND external_url IS NULL
        ELSE starts_at IS NOT NULL AND ends_at > starts_at AND region IS NOT NULL AND place_name IS NOT NULL
            AND address IS NOT NULL AND apply_method IS NOT NULL AND onsite_also IS NOT NULL
            AND (apply_method = 'EXTERNAL') = (external_url IS NOT NULL) END),
    CONSTRAINT event_revisions_reviewed_check CHECK (
        (status IN ('APPROVED', 'REJECTED')) = (reviewed_by_user_id IS NOT NULL AND reviewed_at IS NOT NULL)),
    CONSTRAINT event_revisions_reject_reason_check CHECK (
        (status = 'REJECTED') = (reject_reason IS NOT NULL) AND char_length(reject_reason) BETWEEN 1 AND 500)
);

-- 한 행사에 검수 대기는 하나
CREATE UNIQUE INDEX event_revisions_one_review_idx ON event_revisions (event_id) WHERE status = 'REVIEW';
-- 검수 대기 목록 (오래된 순) · 처리 목록 (최근 순)
CREATE INDEX event_revisions_review_idx ON event_revisions (id) WHERE status = 'REVIEW';
CREATE INDEX event_revisions_done_idx ON event_revisions (id DESC) WHERE reviewed_at IS NOT NULL;
CREATE INDEX event_revisions_event_idx ON event_revisions (event_id, id DESC);

-- 행사 장르 (선택, 여러 개). 동아리와 같은 목록
CREATE TABLE event_genres (
    event_id bigint      NOT NULL,
    genre    varchar(20) NOT NULL,

    CONSTRAINT event_genres_pkey PRIMARY KEY (event_id, genre),
    CONSTRAINT event_genres_event_id_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_genres_genre_check CHECK (genre IN (
        'BREAKING', 'POPPING', 'LOCKING', 'HIPHOP', 'HOUSE', 'KRUMP', 'WAACKING', 'VOGUING',
        'CHOREOGRAPHY', 'KPOP_COVER', 'ETC'))
);

-- 포스터 (공개 사진, 최대 10장, 순서대로). 한 사진은 한 행사에만. 고칠 때는 행사의 행을 지우고 다시 넣는다
CREATE TABLE event_photos (
    event_id bigint   NOT NULL,
    photo_id bigint   NOT NULL,
    position smallint NOT NULL,

    CONSTRAINT event_photos_pkey PRIMARY KEY (event_id, photo_id),
    CONSTRAINT event_photos_position_key UNIQUE (event_id, position),
    CONSTRAINT event_photos_photo_id_key UNIQUE (photo_id),
    CONSTRAINT event_photos_event_id_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_photos_photo_id_fkey FOREIGN KEY (photo_id) REFERENCES photos (id),
    CONSTRAINT event_photos_position_check CHECK (position BETWEEN 0 AND 9)
);
