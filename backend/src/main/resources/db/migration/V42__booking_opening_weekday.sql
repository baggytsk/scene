-- 예약이 열리는 방식 · 동아리의 마지막 활동 순서.
-- 칸과 색인을 더하기만 한다. 앞 서버로 되돌려도 뜨고, 그동안은 모든 공간이 매일 하루씩 열린다

-- 비어 있으면 매일 하루씩, 있으면 그 요일(1 월 ~ 7 일) 0시(서울)에 예약 기간만큼 한 번에 열린다
ALTER TABLE resources
    ADD COLUMN booking_open_weekday smallint,
    ADD CONSTRAINT resources_booking_open_weekday_check CHECK (booking_open_weekday BETWEEN 1 AND 7);

-- 동아리마다 마지막으로 예약한 때. 정기 회차는 새벽 작업이 만들어 활동으로 보지 않는다
CREATE INDEX reservations_club_created_idx ON reservations (club_id, created_at DESC)
    WHERE kind = 'RESERVATION' AND recurrence_id IS NULL;
