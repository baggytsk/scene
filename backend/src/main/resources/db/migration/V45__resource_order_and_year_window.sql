-- 연습실과 물품의 순서 · 연습실을 1년까지 열어 두기.
-- 칸을 더하고 범위를 넓히기만 한다. 앞 서버로 되돌려도 뜨고, 그동안은 이름순으로 보인다

-- 1부터, 연습실과 물품을 따로 센다. 0은 순서를 모르는 앞 서버가 만든 것으로, 맨 뒤에 이름순으로 놓인다
ALTER TABLE resources
    ADD COLUMN sort_order integer NOT NULL DEFAULT 0,
    DROP CONSTRAINT resources_booking_window_check,
    ADD CONSTRAINT resources_booking_window_check CHECK (booking_window_days BETWEEN 1 AND 365);

-- 지금 보이는 순서(이름순) 그대로 시작한다
UPDATE resources s
SET sort_order = n.at
FROM (SELECT id, row_number() OVER (PARTITION BY club_id, kind ORDER BY lower(name COLLATE "C"), id) AS at
      FROM resources
      WHERE deleted_at IS NULL) n
WHERE n.id = s.id;
