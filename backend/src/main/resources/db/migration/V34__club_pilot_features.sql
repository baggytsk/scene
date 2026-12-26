-- 공간 주의사항 동의 · 함께 쓰기 표시 (FN-3) · 게시판 카테고리 (FN-5)
-- 칸과 표를 더하기만 한다. 이전 서버가 쓴 행은 처음 값이나 빈 값이 된다

-- 예약 전에 주의사항 동의를 받는 공간. 주의사항이 비어 있으면 서버가 꺼진 것으로 본다
-- (제약으로 묶지 않는다: 이전 서버로 되돌린 동안 주의사항을 지우면 저장이 실패한다)
ALTER TABLE resources
    ADD COLUMN notice_consent_required boolean NOT NULL DEFAULT false;

ALTER TABLE reservations
    -- 동의한 시각과 그때 글의 SHA-256 (소문자 16진수). 동의를 받지 않은 예약은 둘 다 빈 값
    ADD COLUMN notice_agreed_at   timestamptz,
    ADD COLUMN notice_agreed_hash varchar(64),
    -- '함께 써도 괜찮아요' 표시. 겹치는 예약은 그대로 막는다 (reservations_no_overlap)
    ADD COLUMN open_to_share      boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT reservations_notice_agreed_check
        CHECK ((notice_agreed_at IS NULL) = (notice_agreed_hash IS NULL));

-- 동아리가 정하는 카테고리. 공지와 일반은 행이 없다 (공지는 posts.kind, 일반은 빈 category_id)
CREATE TABLE post_categories (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id  uuid        NOT NULL DEFAULT uuidv7(),
    club_id    bigint      NOT NULL,
    name       varchar(10) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT post_categories_public_id_key UNIQUE (public_id),
    CONSTRAINT post_categories_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    -- 글의 복합 외래 키 (club_id, category_id)의 대상: 다른 동아리의 카테고리는 붙지 않는다
    CONSTRAINT post_categories_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT post_categories_club_id_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT post_categories_name_length_check CHECK (char_length(name) BETWEEN 1 AND 10),
    CONSTRAINT post_categories_name_nfc_check CHECK (name IS NFC NORMALIZED)
);

CREATE UNIQUE INDEX post_categories_club_name_key ON post_categories (club_id, lower(name));

ALTER TABLE posts
    ADD COLUMN category_id bigint,
    -- 카테고리를 지우면 그 글은 일반이 된다
    ADD CONSTRAINT posts_category_fkey FOREIGN KEY (club_id, category_id)
        REFERENCES post_categories (club_id, id) ON DELETE SET NULL (category_id),
    ADD CONSTRAINT posts_category_post_only_check CHECK (category_id IS NULL OR kind = 'POST');

-- 카테고리별 목록 (최신순) · 카테고리를 지울 때 그 글 찾기
CREATE INDEX posts_category_idx ON posts (club_id, category_id, id DESC) WHERE category_id IS NOT NULL;
