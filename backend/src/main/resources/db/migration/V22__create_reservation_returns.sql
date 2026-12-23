-- 사용 후 기록 (FN-3). 예약 하나에 하나. 담당자가 끝난 뒤 남기고 예약 승인 권한자가 확인한다.
-- 메시지 · 사진 중 하나는 있어야 한다는 규칙은 서비스가 본다 (물품 반납은 둘 다 없이 누를 수 있어야 한다).
-- 남긴 사람은 예약의 담당자라 따로 두지 않는다. 예약이 끝나고 90일이 지나면 일괄 처리가 지운다.
CREATE TABLE reservation_returns (
    club_id              bigint      NOT NULL,
    reservation_id       bigint      NOT NULL,
    message              varchar(500),
    confirmed_by_user_id bigint,
    confirmed_at         timestamptz,
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT reservation_returns_pkey PRIMARY KEY (reservation_id),
    -- 사진 표의 복합 외래 키 대상
    CONSTRAINT reservation_returns_club_reservation_key UNIQUE (club_id, reservation_id),
    CONSTRAINT reservation_returns_reservation_fkey
        FOREIGN KEY (club_id, reservation_id) REFERENCES reservations (club_id, id),
    CONSTRAINT reservation_returns_confirmed_by_fkey FOREIGN KEY (confirmed_by_user_id) REFERENCES users (id),
    CONSTRAINT reservation_returns_confirmed_check
        CHECK ((confirmed_by_user_id IS NULL) = (confirmed_at IS NULL))
);

-- 다른 동아리 사진 · 공개 사진은 복합 외래 키라 붙지 않는다
CREATE TABLE reservation_return_photos (
    club_id        bigint   NOT NULL,
    reservation_id bigint   NOT NULL,
    photo_id       bigint   NOT NULL,
    position       smallint NOT NULL,

    CONSTRAINT reservation_return_photos_pkey PRIMARY KEY (reservation_id, photo_id),
    CONSTRAINT reservation_return_photos_position_key UNIQUE (reservation_id, position),
    CONSTRAINT reservation_return_photos_photo_id_key UNIQUE (photo_id),
    CONSTRAINT reservation_return_photos_return_fkey
        FOREIGN KEY (club_id, reservation_id) REFERENCES reservation_returns (club_id, reservation_id),
    CONSTRAINT reservation_return_photos_photo_fkey FOREIGN KEY (club_id, photo_id) REFERENCES photos (club_id, id),
    CONSTRAINT reservation_return_photos_position_check CHECK (position BETWEEN 0 AND 9)
);
