-- 동아리 게시판 (FN-5). 모두 동아리 안 표라 (club_id, …) 복합 외래 키로 같은 동아리 행만 가리킨다.
-- 글 · 댓글은 지워도 행을 남기고 지운 표시만 한다 (누가 지웠는지 기록 · 신고 처리).
CREATE TABLE posts (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid         NOT NULL DEFAULT uuidv7(),
    club_id            bigint       NOT NULL,
    author_user_id     bigint       NOT NULL,
    kind               varchar(10)  NOT NULL,
    title              varchar(100) NOT NULL,
    body               text         NOT NULL,
    pinned_at          timestamptz,
    schedule_starts_at timestamptz,
    schedule_ends_at   timestamptz,
    schedule_all_day   boolean      NOT NULL DEFAULT false,
    schedule_place     varchar(50),
    deleted_at         timestamptz,
    deleted_by_user_id bigint,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    edited_at          timestamptz,

    CONSTRAINT posts_public_id_key UNIQUE (public_id),
    CONSTRAINT posts_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    -- 댓글 · 좋아요의 복합 외래 키 (club_id, post_id)의 대상
    CONSTRAINT posts_club_id_id_key UNIQUE (club_id, id),
    -- 작성자는 그 동아리 멤버십이 있는 사람만. 멤버십 행은 나가도 남으므로 글도 남는다
    CONSTRAINT posts_author_membership_fkey
        FOREIGN KEY (club_id, author_user_id) REFERENCES club_memberships (club_id, user_id),
    CONSTRAINT posts_deleted_by_fkey FOREIGN KEY (deleted_by_user_id) REFERENCES users (id),
    CONSTRAINT posts_kind_check CHECK (kind IN ('POST', 'NOTICE')),
    CONSTRAINT posts_title_length_check CHECK (char_length(title) BETWEEN 1 AND 100),
    CONSTRAINT posts_title_nfc_check CHECK (title IS NFC NORMALIZED),
    CONSTRAINT posts_body_length_check CHECK (char_length(body) BETWEEN 1 AND 5000),
    CONSTRAINT posts_body_nfc_check CHECK (body IS NFC NORMALIZED),
    CONSTRAINT posts_place_length_check CHECK (char_length(schedule_place) BETWEEN 1 AND 50),
    -- 고정 · 일정은 공지만
    CONSTRAINT posts_notice_only_check CHECK (
        kind = 'NOTICE' OR (pinned_at IS NULL AND schedule_starts_at IS NULL)),
    CONSTRAINT posts_schedule_check CHECK (
        (schedule_place IS NULL OR schedule_starts_at IS NOT NULL)
        AND (schedule_ends_at IS NULL OR (schedule_starts_at IS NOT NULL AND schedule_ends_at > schedule_starts_at))
        AND (NOT schedule_all_day OR schedule_ends_at IS NOT NULL)),
    CONSTRAINT posts_deleted_unpinned_check CHECK (deleted_at IS NULL OR pinned_at IS NULL),
    CONSTRAINT posts_deleted_by_check CHECK ((deleted_at IS NULL) = (deleted_by_user_id IS NULL))
);

-- 게시판 목록 (최신순)
CREATE INDEX posts_club_id_idx ON posts (club_id, id DESC) WHERE deleted_at IS NULL;
-- 고정 공지
CREATE INDEX posts_club_pinned_idx ON posts (club_id) WHERE pinned_at IS NOT NULL;
-- 다가오는 일정
CREATE INDEX posts_club_schedule_idx ON posts (club_id, schedule_starts_at)
    WHERE schedule_starts_at IS NOT NULL AND deleted_at IS NULL;
-- 내가 쓴 글
CREATE INDEX posts_author_idx ON posts (author_user_id, id DESC);

-- 댓글 · 답글(한 단계). 답글의 부모는 같은 글의 댓글만
CREATE TABLE post_comments (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id          uuid          NOT NULL DEFAULT uuidv7(),
    club_id            bigint        NOT NULL,
    post_id            bigint        NOT NULL,
    parent_comment_id  bigint,
    author_user_id     bigint        NOT NULL,
    body               varchar(1000) NOT NULL,
    deleted_at         timestamptz,
    deleted_by_user_id bigint,
    created_at         timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT post_comments_public_id_key UNIQUE (public_id),
    CONSTRAINT post_comments_public_id_v7_check CHECK (uuid_extract_version(public_id) = 7),
    -- 답글 외래 키 (post_id, parent_comment_id)의 대상
    CONSTRAINT post_comments_post_id_id_key UNIQUE (post_id, id),
    -- 댓글 좋아요 외래 키 (club_id, comment_id)의 대상
    CONSTRAINT post_comments_club_id_id_key UNIQUE (club_id, id),
    CONSTRAINT post_comments_post_fkey FOREIGN KEY (club_id, post_id) REFERENCES posts (club_id, id),
    CONSTRAINT post_comments_parent_fkey
        FOREIGN KEY (post_id, parent_comment_id) REFERENCES post_comments (post_id, id),
    CONSTRAINT post_comments_author_membership_fkey
        FOREIGN KEY (club_id, author_user_id) REFERENCES club_memberships (club_id, user_id),
    CONSTRAINT post_comments_deleted_by_fkey FOREIGN KEY (deleted_by_user_id) REFERENCES users (id),
    CONSTRAINT post_comments_body_length_check CHECK (char_length(body) BETWEEN 1 AND 1000),
    CONSTRAINT post_comments_body_nfc_check CHECK (body IS NFC NORMALIZED),
    CONSTRAINT post_comments_deleted_by_check CHECK ((deleted_at IS NULL) = (deleted_by_user_id IS NULL))
);

CREATE INDEX post_comments_post_idx ON post_comments (post_id, id);
-- 내가 댓글 단 글
CREATE INDEX post_comments_author_idx ON post_comments (author_user_id, post_id);

CREATE TABLE post_likes (
    club_id    bigint      NOT NULL,
    post_id    bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT post_likes_pkey PRIMARY KEY (post_id, user_id),
    CONSTRAINT post_likes_post_fkey FOREIGN KEY (club_id, post_id) REFERENCES posts (club_id, id),
    CONSTRAINT post_likes_membership_fkey
        FOREIGN KEY (club_id, user_id) REFERENCES club_memberships (club_id, user_id)
);

-- 내가 좋아요한 글
CREATE INDEX post_likes_user_idx ON post_likes (user_id, post_id);

CREATE TABLE post_comment_likes (
    club_id    bigint      NOT NULL,
    comment_id bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT post_comment_likes_pkey PRIMARY KEY (comment_id, user_id),
    CONSTRAINT post_comment_likes_comment_fkey
        FOREIGN KEY (club_id, comment_id) REFERENCES post_comments (club_id, id),
    CONSTRAINT post_comment_likes_membership_fkey
        FOREIGN KEY (club_id, user_id) REFERENCES club_memberships (club_id, user_id)
);
