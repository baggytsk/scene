-- 장르 목록을 13개로 바꾼다: 걸스힙합 · 댄스홀 · 소울 · 텃팅을 더하고, K-POP 커버 · 기타를 뺀다.
-- 뺀 장르를 고른 동아리 · 행사는 그 장르만 지운다 (장르는 선택이라 비어도 된다)
DELETE FROM club_genres WHERE genre IN ('KPOP_COVER', 'ETC');
DELETE FROM event_genres WHERE genre IN ('KPOP_COVER', 'ETC');

ALTER TABLE club_genres
    DROP CONSTRAINT club_genres_genre_check,
    ADD CONSTRAINT club_genres_genre_check CHECK (genre IN (
        'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING',
        'CHOREOGRAPHY', 'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING'));

ALTER TABLE event_genres
    DROP CONSTRAINT event_genres_genre_check,
    ADD CONSTRAINT event_genres_genre_check CHECK (genre IN (
        'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING',
        'CHOREOGRAPHY', 'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING'));
