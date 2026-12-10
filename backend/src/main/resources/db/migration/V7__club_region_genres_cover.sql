-- 지역은 시 · 도 17개 코드 (FN-2 · FN-22 찾기 필터). 화면 이름은 앱이 갖는다.
ALTER TABLE clubs
    ADD CONSTRAINT clubs_region_check CHECK (region IN (
        'SEOUL', 'BUSAN', 'DAEGU', 'INCHEON', 'GWANGJU', 'DAEJEON', 'ULSAN', 'SEJONG', 'GYEONGGI',
        'GANGWON', 'CHUNGBUK', 'CHUNGNAM', 'JEONBUK', 'JEONNAM', 'GYEONGBUK', 'GYEONGNAM', 'JEJU'));

-- 동아리 대표 사진 (공개 사진). 비어 있으면 사진 없음
ALTER TABLE clubs
    ADD COLUMN cover_photo_id bigint,
    ADD CONSTRAINT clubs_cover_photo_id_fkey FOREIGN KEY (cover_photo_id) REFERENCES photos (id);

-- 동아리 장르 (선택, 여러 개). 행사 장르와 같은 목록. 동아리 안 두 행을 잇지 않아 부모 하나만 가리킨다
CREATE TABLE club_genres (
    club_id bigint      NOT NULL,
    genre   varchar(20) NOT NULL,

    CONSTRAINT club_genres_pkey PRIMARY KEY (club_id, genre),
    CONSTRAINT club_genres_club_id_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT club_genres_genre_check CHECK (genre IN (
        'BREAKING', 'POPPING', 'LOCKING', 'HIPHOP', 'HOUSE', 'KRUMP', 'WAACKING', 'VOGUING',
        'CHOREOGRAPHY', 'KPOP_COVER', 'ETC'))
);

-- 소유자 멤버십의 첫 기록 (처음 역할)
ALTER TABLE membership_history DROP CONSTRAINT membership_history_action_check;
ALTER TABLE membership_history
    ADD CONSTRAINT membership_history_action_check CHECK (action IN (
        'CREATED', 'APPLIED', 'APPROVED', 'AUTO_JOINED', 'REJECTED', 'CANCELED', 'EXPIRED',
        'LEFT', 'KICKED', 'ROLE_CHANGED', 'OWNER_TRANSFERRED', 'WITHDRAWN'));
