-- 사진 한 장 (FN-12). 서버가 다시 저장한 줄인 본 · 썸네일 두 벌이 저장소에 있고, 이 행은 그 기록이다.
-- 올리면 TEMP(비공개 temp/ 경로), 글 · 프로필에 붙이면 IN_USE(공개 경로로 복사), 바뀌거나 지워지면 DELETED.
-- 파일 정리는 일괄 처리가 한다. 저장소 키는 상태 · 공개 여부 · public_id로 만들므로 열로 두지 않는다.
CREATE TABLE photos (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id     uuid        NOT NULL DEFAULT uuidv7(),
    owner_user_id bigint      NOT NULL,
    club_id       bigint,
    purpose       varchar(20) NOT NULL,
    visibility    varchar(10) NOT NULL,
    status        varchar(10) NOT NULL DEFAULT 'TEMP',
    width         integer     NOT NULL,
    height        integer     NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    used_at       timestamptz,

    CONSTRAINT photos_public_id_key UNIQUE (public_id),
    CONSTRAINT photos_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT photos_owner_user_id_fkey FOREIGN KEY (owner_user_id) REFERENCES users (id),
    CONSTRAINT photos_club_id_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    -- 동아리 내부 사진을 가리키는 표가 (club_id, photo_id) 복합 외래 키로 같은 동아리 사진만 붙이게
    CONSTRAINT photos_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT photos_purpose_check CHECK (purpose IN
        ('USER_PROFILE', 'CLUB_COVER', 'EVENT', 'MEMBER_PROFILE', 'CLUB_POST', 'CLUB_ITEM')),
    CONSTRAINT photos_visibility_check CHECK (visibility IN ('PUBLIC', 'CLUB')),
    -- 용도가 공개 여부를 정한다. 올린 뒤 바꾸지 않는다
    CONSTRAINT photos_visibility_by_purpose_check CHECK (
        (visibility = 'PUBLIC') = (purpose IN ('USER_PROFILE', 'CLUB_COVER', 'EVENT'))),
    CONSTRAINT photos_club_by_visibility_check CHECK ((visibility = 'CLUB') = (club_id IS NOT NULL)),
    CONSTRAINT photos_status_check CHECK (status IN ('TEMP', 'IN_USE', 'DELETED')),
    CONSTRAINT photos_used_by_status_check CHECK ((status = 'TEMP') = (used_at IS NULL)),
    CONSTRAINT photos_size_check CHECK (width > 0 AND height > 0)
);

-- 한 사람이 24시간 안에 올린 수
CREATE INDEX photos_owner_created_idx ON photos (owner_user_id, created_at);
-- 붙이지 않은 사진 정리
CREATE INDEX photos_temp_created_idx ON photos (created_at) WHERE status = 'TEMP';
