-- 시험 계정: 지표에서 뺀다. 켜는 화면은 없고 운영 절차로 켠다 (deploy/README.md)
ALTER TABLE users ADD COLUMN is_test boolean NOT NULL DEFAULT false;

-- 서비스 관리자가 한 일 중 다른 표에 처리한 사람이 남지 않는 것 (FN-51). 덧붙이기만 한다.
-- reason만 나중에 비운다: 1년이 지나거나, 이전 · 새 소유자의 탈퇴가 끝나면
CREATE TABLE admin_actions (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    action           varchar(20)  NOT NULL,
    admin_user_id    bigint       NOT NULL,
    -- 새 소유자 · 넣거나 뺀 관리자
    subject_user_id  bigint       NOT NULL,
    club_id          bigint,
    previous_user_id bigint,
    reason           varchar(200),
    created_at       timestamptz  NOT NULL,

    CONSTRAINT admin_actions_admin_fkey FOREIGN KEY (admin_user_id) REFERENCES users (id),
    CONSTRAINT admin_actions_subject_fkey FOREIGN KEY (subject_user_id) REFERENCES users (id),
    CONSTRAINT admin_actions_club_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT admin_actions_previous_fkey FOREIGN KEY (previous_user_id) REFERENCES users (id),
    CONSTRAINT admin_actions_action_check CHECK (action IN ('OWNER_RECOVERED', 'ADMIN_GRANTED', 'ADMIN_REVOKED')),
    CONSTRAINT admin_actions_fields_check CHECK (
        (action = 'OWNER_RECOVERED') = (club_id IS NOT NULL)
        AND (action = 'OWNER_RECOVERED') = (previous_user_id IS NOT NULL)
        AND (action = 'OWNER_RECOVERED' OR reason IS NULL)),
    CONSTRAINT admin_actions_reason_check CHECK (char_length(reason) >= 1 AND reason IS NFC NORMALIZED)
);

-- 행사 조회 수 (FN-65). 날짜(서울) · 행사별 횟수만. 누가 봤는지는 남기지 않는다
CREATE TABLE event_view_stats (
    day                date    NOT NULL,
    event_id           bigint  NOT NULL,
    views              integer NOT NULL DEFAULT 0,
    -- 회원의 동아리 학교와 주최 동아리 학교를 비교할 수 있는 조회, 그중 학교가 다른 조회
    comparable_views   integer NOT NULL DEFAULT 0,
    cross_school_views integer NOT NULL DEFAULT 0,
    -- 앱 밖 신청 주소로 나간 횟수
    link_opens         integer NOT NULL DEFAULT 0,

    CONSTRAINT event_view_stats_pkey PRIMARY KEY (day, event_id),
    CONSTRAINT event_view_stats_event_fkey FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT event_view_stats_count_check CHECK (
        cross_school_views >= 0 AND cross_school_views <= comparable_views AND comparable_views <= views
        AND link_opens >= 0)
);

-- 나중에 다시 셀 수 없는 주간 숫자만 (활동 회원). 나머지는 원래 표에서 그때 센다
CREATE TABLE weekly_metrics (
    week_start date        NOT NULL,
    metric     varchar(30) NOT NULL,
    value      integer     NOT NULL,

    CONSTRAINT weekly_metrics_pkey PRIMARY KEY (week_start, metric),
    CONSTRAINT weekly_metrics_monday_check CHECK (extract(isodow FROM week_start) = 1),
    CONSTRAINT weekly_metrics_metric_check CHECK (metric IN ('ACTIVE_MEMBERS')),
    CONSTRAINT weekly_metrics_value_check CHECK (value >= 0)
);
