-- 역할의 순서. 부원 목록도 이 순서로 묶는다.
-- 1부터. 0은 아직 순서를 정하지 않은 것(새로 만든 역할 포함)으로 맨 뒤에 만든 순으로 놓인다.
-- 칸을 더하기만 한다. 앞 서버로 되돌려도 뜨고, 그동안은 만든 순으로 보인다
ALTER TABLE club_roles ADD COLUMN sort_order integer NOT NULL DEFAULT 0;
