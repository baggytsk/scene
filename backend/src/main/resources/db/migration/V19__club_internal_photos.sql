-- 동아리 내부 사진: 글 사진 · 동아리별 프로필 사진.
-- 둘 다 (club_id, photo_id) 복합 외래 키라 다른 동아리 사진 · 공개 사진(club_id 없음)은 붙지 않는다.
CREATE TABLE post_photos (
    club_id  bigint   NOT NULL,
    post_id  bigint   NOT NULL,
    photo_id bigint   NOT NULL,
    position smallint NOT NULL,

    CONSTRAINT post_photos_pkey PRIMARY KEY (post_id, photo_id),
    CONSTRAINT post_photos_position_key UNIQUE (post_id, position),
    CONSTRAINT post_photos_photo_id_key UNIQUE (photo_id),
    CONSTRAINT post_photos_post_fkey FOREIGN KEY (club_id, post_id) REFERENCES posts (club_id, id),
    CONSTRAINT post_photos_photo_fkey FOREIGN KEY (club_id, photo_id) REFERENCES photos (club_id, id),
    CONSTRAINT post_photos_position_check CHECK (position BETWEEN 0 AND 9)
);

-- 비우면 전역 프로필 사진을 쓴다
ALTER TABLE club_memberships
    ADD COLUMN profile_photo_id bigint,
    ADD CONSTRAINT club_memberships_profile_photo_fkey
        FOREIGN KEY (club_id, profile_photo_id) REFERENCES photos (club_id, id);
