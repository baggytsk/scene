-- 내 포지션 (회원 정보, 모두 선택). 주 장르만 같은 동아리 부원에게 보이고 나머지는 본인만 본다.
-- joined_year: 춤 동아리나 크루에 처음 들어간 해. 올해보다 뒤인지는 서버가 본다
CREATE TABLE user_positions (
    user_id     bigint        NOT NULL,
    dance_major boolean,
    joined_year smallint,
    genres      varchar(20)[] NOT NULL DEFAULT '{}',  -- 고른 순서
    updated_at  timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT user_positions_pkey PRIMARY KEY (user_id),
    CONSTRAINT user_positions_user_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT user_positions_joined_year_check CHECK (joined_year BETWEEN 1980 AND 2100),
    CONSTRAINT user_positions_genres_check CHECK (genres <@ ARRAY[
        'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING', 'CHOREOGRAPHY',
        'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING', 'AFRO']::varchar(20)[])
);

-- 기수: 동아리마다 다르다. 나가도 남아 다시 가입하면 이어지고, 회원 탈퇴가 끝나면 비운다
ALTER TABLE club_memberships
    ADD COLUMN cohort smallint,
    ADD CONSTRAINT club_memberships_cohort_check CHECK (cohort BETWEEN 1 AND 999);
