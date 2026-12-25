-- 물품 대여의 반납 (FN-4). 반납한 예약은 CONFIRMED가 아니므로 reservations_no_overlap에서 바로 비켜난다.
-- 사용 후 기록(reservation_returns)은 90일 뒤와 탈퇴 때 지우므로, 반납 여부는 예약 행에 남긴다.
ALTER TABLE reservations
    ADD COLUMN returned_at         timestamptz,
    ADD COLUMN returned_by_user_id bigint,
    ADD CONSTRAINT reservations_returned_by_fkey FOREIGN KEY (returned_by_user_id) REFERENCES users (id),
    ADD CONSTRAINT reservations_returned_check CHECK (
        (status = 'RETURNED') = (returned_at IS NOT NULL)
        AND (returned_at IS NULL) = (returned_by_user_id IS NULL)),
    DROP CONSTRAINT reservations_status_check,
    ADD CONSTRAINT reservations_status_check CHECK (
        status IN ('PENDING', 'CONFIRMED', 'REJECTED', 'CANCELED', 'RETURNED'));
