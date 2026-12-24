-- 서비스가 공개된 게시물을 보고 정리한 행사 (FN-32). host_name이 있으면 모은 행사다: 주최는 회원이 아니라 글자이고,
-- 신청은 앱 안에서 받지 않으며, 등록한 사람이 아니라 지금의 서비스 관리자가 관리한다.
ALTER TABLE events
    ADD COLUMN host_name         varchar(100),
    -- 원본을 마지막으로 확인한 날
    ADD COLUMN source_checked_on date,
    -- '유료 · 무료' 대신 보일 가격 글
    ADD COLUMN price_note        varchar(100),
    -- START_ONLY: ends_at은 다음 날 0시 · DATE_ONLY: starts_at도 그날 0시 (서울)
    ADD COLUMN time_known        varchar(10) NOT NULL DEFAULT 'FULL',
    -- 한 번에 넣은 묶음. 묶음을 되돌리면 비워서, 하나씩 내린 행사와 구별한다
    ADD COLUMN import_id         uuid,
    ADD CONSTRAINT events_time_known_check CHECK (time_known IN ('FULL', 'START_ONLY', 'DATE_ONLY')),
    ADD CONSTRAINT events_collected_check CHECK (CASE WHEN host_name IS NULL
        THEN source_checked_on IS NULL AND price_note IS NULL AND time_known = 'FULL' AND import_id IS NULL
        ELSE host_club_id IS NULL AND apply_method <> 'IN_APP' AND source_checked_on IS NOT NULL END),
    ADD CONSTRAINT events_collected_text_check CHECK (
        char_length(host_name) >= 1 AND char_length(price_note) >= 1
        AND (host_name IS NULL OR host_name IS NFC NORMALIZED)
        AND (price_note IS NULL OR price_note IS NFC NORMALIZED));

CREATE INDEX events_import_idx ON events (import_id) WHERE import_id IS NOT NULL;

-- 형태 두 가지: 클래스 · 공연 프로젝트
ALTER TABLE events DROP CONSTRAINT events_kind_check;
ALTER TABLE events ADD CONSTRAINT events_kind_check CHECK (
    kind IN ('WORKSHOP', 'BATTLE', 'JAM', 'PERFORMANCE', 'PARTY', 'MEETUP', 'CLASS', 'PROJECT'));
