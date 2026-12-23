-- 가입 이유 (선택). 운영진이 신청을 볼 때만 쓰므로 대기일 때만 갖고, 처리 · 취소 · 만료되면 비운다
ALTER TABLE club_memberships
    ADD COLUMN apply_reason varchar(100),
    ADD CONSTRAINT club_memberships_apply_reason_check CHECK (apply_reason IS NULL OR status = 'PENDING');

-- 마지막 신청 때 동의한 개인정보 제공 문구의 판. 이 칸이 생기기 전 신청과 동아리를 만든 사람은 비어 있다
ALTER TABLE club_memberships
    ADD COLUMN consent_version varchar(10);
