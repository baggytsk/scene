-- 게시판 카테고리의 순서.
-- 칸을 더하기만 한다. 앞 서버로 되돌려도 뜨고, 그동안은 만든 순서로 보인다

-- 1부터. 0은 순서를 모르는 앞 서버가 만든 것으로, 맨 뒤에 만든 순서로 놓인다
ALTER TABLE post_categories
    ADD COLUMN sort_order smallint NOT NULL DEFAULT 0;

UPDATE post_categories c
SET sort_order = n.at
FROM (SELECT id, row_number() OVER (PARTITION BY club_id ORDER BY id) AS at FROM post_categories) n
WHERE n.id = c.id;
