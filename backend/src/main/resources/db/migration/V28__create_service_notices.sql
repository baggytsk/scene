-- 서비스 공지 (FN-51 · FN-6 전체 공지). 약관 · 처리방침이 바뀌기 전에 알렸다는 기록이기도 하다.
-- published_at은 바뀌지 않고, 중요 공지는 서비스가 고치기를 막는다. 내려도 행은 남긴다.
CREATE TABLE service_notices (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid         NOT NULL DEFAULT uuidv7(),
    title              varchar(100) NOT NULL,
    body               text         NOT NULL,
    -- 올릴 때 활동 회원 전원에게 알림
    important          boolean      NOT NULL,
    written_by_user_id bigint       NOT NULL,
    published_at       timestamptz  NOT NULL,
    edited_at          timestamptz,
    removed_at         timestamptz,
    removed_by_user_id bigint,

    CONSTRAINT service_notices_public_id_key UNIQUE (public_id),
    CONSTRAINT service_notices_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    CONSTRAINT service_notices_written_by_fkey FOREIGN KEY (written_by_user_id) REFERENCES users (id),
    CONSTRAINT service_notices_removed_by_fkey FOREIGN KEY (removed_by_user_id) REFERENCES users (id),
    CONSTRAINT service_notices_title_length_check CHECK (char_length(title) >= 1),
    CONSTRAINT service_notices_body_length_check CHECK (char_length(body) BETWEEN 1 AND 5000),
    CONSTRAINT service_notices_text_nfc_check CHECK (title IS NFC NORMALIZED AND body IS NFC NORMALIZED),
    CONSTRAINT service_notices_important_locked_check CHECK (NOT important OR edited_at IS NULL),
    CONSTRAINT service_notices_removed_check CHECK ((removed_at IS NULL) = (removed_by_user_id IS NULL))
);

CREATE INDEX service_notices_visible_idx ON service_notices (id DESC) WHERE removed_at IS NULL;

-- 고치기 전 글. 화면은 없고 필요할 때 SQL로 본다
CREATE TABLE service_notice_revisions (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    notice_id           bigint       NOT NULL,
    title               varchar(100) NOT NULL,
    body                text         NOT NULL,
    replaced_at         timestamptz  NOT NULL,
    replaced_by_user_id bigint       NOT NULL,

    CONSTRAINT service_notice_revisions_notice_fkey FOREIGN KEY (notice_id) REFERENCES service_notices (id),
    CONSTRAINT service_notice_revisions_replaced_by_fkey FOREIGN KEY (replaced_by_user_id) REFERENCES users (id)
);

CREATE INDEX service_notice_revisions_notice_idx ON service_notice_revisions (notice_id);
