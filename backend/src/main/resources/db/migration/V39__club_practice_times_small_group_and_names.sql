-- 정기 연습 시간: 소개에만 보인다 (예약과 상관없음). 끝이 시작보다 이르면 다음 날. weekday 1 = 월
CREATE TABLE club_practice_times (
    club_id   bigint   NOT NULL,
    weekday   smallint NOT NULL,
    starts_at time     NOT NULL,
    ends_at   time     NOT NULL,

    CONSTRAINT club_practice_times_pkey PRIMARY KEY (club_id, weekday, starts_at),
    CONSTRAINT club_practice_times_club_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT club_practice_times_weekday_check CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT club_practice_times_length_check CHECK (ends_at <> starts_at)
);

-- 소모임: 구분(type)의 새 값이 아니라 표시. 앞 서버로 되돌려도 동아리 · 크루로 읽힌다
ALTER TABLE clubs
    ADD COLUMN small_group boolean NOT NULL DEFAULT false;

-- 같은 학교의 같은 이름: 대소문자와 띄어쓰기를 무시한다
DROP INDEX clubs_school_name_key;
CREATE UNIQUE INDEX clubs_school_name_key
    ON clubs (school_id, lower(regexp_replace(name, '\s', '', 'g') COLLATE "C")) WHERE deleted_at IS NULL;

-- 동아리 이름을 바꾼 기록. 서비스 관리자만 본다. 소유자의 30일은 by_admin이 아닌 마지막 기록에서 센다.
-- reason은 관리자가 바꾼 이유이고 1년 뒤 비운다
CREATE TABLE club_name_history (
    id            bigint GENERATED ALWAYS AS IDENTITY,
    club_id       bigint       NOT NULL,
    name_before   text         NOT NULL,
    name_after    text         NOT NULL,
    actor_user_id bigint       NOT NULL,
    by_admin      boolean      NOT NULL DEFAULT false,
    reason        varchar(200),
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT club_name_history_pkey PRIMARY KEY (id),
    CONSTRAINT club_name_history_club_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT club_name_history_actor_fkey FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT club_name_history_reason_check CHECK (by_admin OR reason IS NULL)
);
CREATE INDEX club_name_history_club_idx ON club_name_history (club_id, id DESC);
