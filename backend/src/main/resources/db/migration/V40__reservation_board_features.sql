-- 예약 거절 사유 · 점검 · 예약 가능 시간 · 물품 장소 · 정기 예약의 부원 · 게시판 새 글 수.
-- 칸과 표를 더하기만 한다. 앞 서버로 되돌려도 뜨고, 점검은 차단으로 남아 예약을 계속 막는다

-- 거절 사유는 전달한 경우에만 신청자에게 보이고, 거절한 시각(decided_at)에서 90일 뒤 비운다
ALTER TABLE reservations
    ADD COLUMN reject_reason        varchar(200),
    ADD COLUMN reject_reason_shared boolean NOT NULL DEFAULT false,
    ADD COLUMN maintenance          boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT reservations_maintenance_check CHECK (NOT maintenance OR kind = 'BLOCK');

-- 예약 가능 시간(서울). 끝이 시작보다 이르면 다음 날까지. 0 ~ 24는 제한 없음
ALTER TABLE resources
    ADD COLUMN open_hour     smallint NOT NULL DEFAULT 0,
    ADD COLUMN close_hour    smallint NOT NULL DEFAULT 24,
    ADD COLUMN storage_place varchar(50),
    ADD COLUMN pickup_place  varchar(50),
    ADD CONSTRAINT resources_hours_check CHECK (open_hour BETWEEN 0 AND 23 AND close_hour BETWEEN 1 AND 24
                                                AND open_hour <> close_hour);

-- 정기 예약을 함께 쓰는 부원. 새 회차를 만들 때 이 사람들을 넣는다. 나가면 서비스가 지운다
CREATE TABLE recurring_reservation_members (
    club_id       bigint NOT NULL,
    recurrence_id bigint NOT NULL,
    user_id       bigint NOT NULL,

    CONSTRAINT recurring_reservation_members_pkey PRIMARY KEY (recurrence_id, user_id),
    CONSTRAINT recurring_reservation_members_recurrence_fkey
        FOREIGN KEY (club_id, recurrence_id) REFERENCES recurring_reservations (club_id, id),
    CONSTRAINT recurring_reservation_members_membership_fkey
        FOREIGN KEY (club_id, user_id) REFERENCES club_memberships (club_id, user_id)
);

-- 게시판 전체 목록에서 본 가장 새 글의 번호. 비어 있으면 가입한 뒤의 글이 새 글이다.
-- 지금 부원은 다 본 것으로 시작한다 (배포한 날 옛 글이 모두 새 글로 나오지 않게)
ALTER TABLE club_memberships
    ADD COLUMN board_seen_post_id bigint;
UPDATE club_memberships m
SET board_seen_post_id = p.id
FROM (SELECT club_id, max(id) AS id FROM posts GROUP BY club_id) p
WHERE p.club_id = m.club_id AND m.status = 'ACTIVE';
