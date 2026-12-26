-- 내가 신청했어요: 앱 밖에서 신청하는 행사에 본인만 보는 표시 (FN-10)
-- 앱 안 신청(event_applications)과 표를 나눠 주최자 명단 · 신청 수 · 정원 · 지표에 섞이지 않는다
CREATE TABLE event_applied_marks (
    event_id   bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_applied_marks_pkey PRIMARY KEY (user_id, event_id),
    CONSTRAINT event_applied_marks_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_applied_marks_user_fkey FOREIGN KEY (user_id) REFERENCES users (id)
);
