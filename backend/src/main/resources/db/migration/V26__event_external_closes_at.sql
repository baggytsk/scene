-- 외부 신청 마감 (FN-31). 선택이고 검수 대상이 아니다.
-- 신청 방식은 수정본 승인으로 따로 바뀌어 두 값이 잠깐 어긋날 수 있으므로 CHECK로 묶지 않는다 (앱은 외부 신청일 때만 보인다)
ALTER TABLE events ADD COLUMN external_closes_at timestamptz;
