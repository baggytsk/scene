-- 모은 행사의 포스터 원본(드라이브 파일)의 MD5. 앱은 사진을 다시 저장해 원본과 견줄 수 없어 따로 적는다.
-- null: 붙인 적 없음 · 빈 글자: 붙인 적은 있지만 원본을 모름. 포스터를 떼도 남겨, 앱에서 뺀 포스터가 저절로 다시 붙지 않게 한다
ALTER TABLE events ADD COLUMN poster_source_md5 varchar(32);

UPDATE events SET poster_source_md5 = '' WHERE host_name IS NOT NULL;
