-- 행사 형태를 여러 개 고른다. 화면과 필터는 kinds만 본다.
-- kind는 업데이트하지 않은 앱(빌드 7까지)과 되돌린 서버가 읽는 값: 첫 형태와 가장 가까운 옛 형태를 서버가 함께 적는다.
-- kinds가 비면 되돌린 서버가 넣은 행사라 kind를 읽는다
ALTER TABLE events ADD COLUMN kinds text[];

UPDATE events SET kinds = ARRAY[CASE kind
    WHEN 'JAM' THEN 'MEETUP' WHEN 'PERFORMANCE' THEN 'SHOWCASE' WHEN 'PROJECT' THEN 'CLASS' ELSE kind END];

ALTER TABLE events
    ADD CONSTRAINT events_kinds_check CHECK (cardinality(kinds) >= 1 AND kinds <@ ARRAY[
        'BATTLE', 'COMPETITION', 'SHOWCASE', 'REGULAR_SHOW', 'PARTY', 'MEETUP', 'CLASS', 'WORKSHOP']),
    -- 모은 행사에서 시트에만 있는 칸 (형식 문구 · 가격 줄 · 신청 링크들 등, CollectedDetails)
    ADD COLUMN source_details jsonb,
    ADD CONSTRAINT events_source_details_check CHECK (source_details IS NULL OR host_name IS NOT NULL),
    -- 원본의 안내를 그대로 옮기면 1000자를 넘는다
    ALTER COLUMN eligibility TYPE varchar(3000),
    ALTER COLUMN notes TYPE varchar(3000),
    ALTER COLUMN lineup TYPE varchar(3000);

-- 장르: 아프로를 더하고, 행사에는 올장르(ALL)도 둔다. 장르로 찾으면 올장르 행사가 늘 함께 나온다
ALTER TABLE club_genres
    DROP CONSTRAINT club_genres_genre_check,
    ADD CONSTRAINT club_genres_genre_check CHECK (genre IN (
        'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING',
        'CHOREOGRAPHY', 'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING', 'AFRO'));

ALTER TABLE event_genres
    DROP CONSTRAINT event_genres_genre_check,
    ADD CONSTRAINT event_genres_genre_check CHECK (genre IN (
        'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING',
        'CHOREOGRAPHY', 'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING', 'AFRO', 'ALL'));
