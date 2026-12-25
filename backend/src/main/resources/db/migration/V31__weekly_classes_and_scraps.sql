-- 매주 하는 수업: starts_at · ends_at은 첫 수업이고, 요일과 마지막 수업일을 따로 둔다.
-- last_ends_at은 마지막 수업이 끝나는 때(매주가 아니면 ends_at과 같다). 마지막 수업일을 모르면 첫 수업부터 12주로 본다.
-- 식은 WeeklyClass.lastEnd와 같다. 되돌린 서버가 고쳐도 맞도록 DB가 계산한다
ALTER TABLE events
    ADD COLUMN weekly_days text[],
    ADD COLUMN weekly_until date,
    ADD CONSTRAINT events_weekly_check CHECK (
        (weekly_days IS NOT NULL OR weekly_until IS NULL)
        AND (weekly_days IS NULL OR cardinality(weekly_days) >= 1 AND weekly_days <@ ARRAY[
            'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'])),
    ADD COLUMN last_ends_at timestamptz NOT NULL GENERATED ALWAYS AS (
        CASE WHEN weekly_days IS NULL THEN ends_at
             ELSE GREATEST(ends_at, ((COALESCE(weekly_until, (starts_at AT TIME ZONE 'Asia/Seoul')::date + 84)
                   + (starts_at AT TIME ZONE 'Asia/Seoul')::time) + (ends_at - starts_at)) AT TIME ZONE 'Asia/Seoul')
        END) STORED;

-- 행사 스크랩: 나만 보는 모음 (수를 보이지 않는다)
CREATE TABLE event_scraps (
    event_id   bigint      NOT NULL,
    user_id    bigint      NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT event_scraps_pkey PRIMARY KEY (user_id, event_id),
    CONSTRAINT event_scraps_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_scraps_user_fkey FOREIGN KEY (user_id) REFERENCES users (id)
);
