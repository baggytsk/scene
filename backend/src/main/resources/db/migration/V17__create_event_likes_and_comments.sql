-- 행사 목록 · 캘린더 (FN-69 · FN-26): 공개된 · 취소된, 지우지 않은 행사를 시작 시각으로 찾는다.
-- 질의에 같은 조건을 글자 그대로 써야 이 인덱스를 쓴다.
CREATE INDEX events_public_idx ON events (starts_at)
    WHERE deleted_at IS NULL AND status IN ('PUBLISHED', 'CANCELED');

-- 목록 질의는 '기간 시작 − 7일' 뒤에 시작한 행사만 본다. 그 전제를 DB도 지킨다 (EventService.MAX_LENGTH와 같이 바꾼다)
ALTER TABLE events ADD CONSTRAINT events_length_check CHECK (ends_at <= starts_at + interval '168 hours');

-- 행사 좋아요. 수는 열로 두지 않고 센다
CREATE TABLE event_likes (
    event_id   bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_likes_pkey PRIMARY KEY (event_id, user_id),
    CONSTRAINT event_likes_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_likes_user_fkey FOREIGN KEY (user_id) REFERENCES users (id)
);

-- 행사 댓글 · 답글(한 단계, 서비스가 본다). 전체 공개 공간이라 동아리 멤버십이 아니라 회원을 가리킨다
CREATE TABLE event_comments (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id         uuid          NOT NULL DEFAULT uuidv7(),
    event_id          bigint        NOT NULL,
    parent_comment_id bigint,
    author_user_id    bigint        NOT NULL,
    -- 쓸 때 작성자가 행사 관리자였나 ('주최' 표시). 운영진이 바뀌어도 지난 답의 표시는 남는다
    by_host           boolean       NOT NULL DEFAULT false,
    body              varchar(1000) NOT NULL,
    deleted_at        timestamptz,
    created_at        timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT event_comments_public_id_key UNIQUE (public_id),
    CONSTRAINT event_comments_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    -- 답글 외래 키의 대상이자 행사별 댓글 읽기 인덱스
    CONSTRAINT event_comments_event_id_id_key UNIQUE (event_id, id),
    CONSTRAINT event_comments_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_comments_parent_fkey
        FOREIGN KEY (event_id, parent_comment_id) REFERENCES event_comments (event_id, id),
    CONSTRAINT event_comments_author_fkey FOREIGN KEY (author_user_id) REFERENCES users (id),
    CONSTRAINT event_comments_body_length_check CHECK (char_length(body) BETWEEN 1 AND 1000),
    CONSTRAINT event_comments_body_nfc_check CHECK (body IS NFC NORMALIZED)
);

CREATE TABLE event_comment_likes (
    comment_id bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_comment_likes_pkey PRIMARY KEY (comment_id, user_id),
    CONSTRAINT event_comment_likes_comment_fkey FOREIGN KEY (comment_id) REFERENCES event_comments (id),
    CONSTRAINT event_comment_likes_user_fkey FOREIGN KEY (user_id) REFERENCES users (id)
);
