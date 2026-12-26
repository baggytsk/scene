-- 가입 질문: [{id, label, kind, options, required}]. 질문을 바꾸면 새 번호가 된다
ALTER TABLE clubs
    ADD COLUMN join_questions jsonb NOT NULL DEFAULT '[]';

-- 가입 질문의 답: [{label, answer}], 질문 순서대로. 신청이 처리되면 비운다.
-- 이 칸을 모르는 앞 서버로 되돌려도 승인 · 거절이 되도록 대기일 때만이라는 CHECK는 걸지 않는다
ALTER TABLE club_memberships
    ADD COLUMN apply_answers jsonb;

-- 거절 사유를 신청자에게도 보일지. 이 칸이 생기기 전 사유는 운영진 기록에만 남는다
ALTER TABLE membership_history
    ADD COLUMN reason_shared boolean NOT NULL DEFAULT false;
