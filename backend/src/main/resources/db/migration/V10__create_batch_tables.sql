-- 일괄 처리. shedlock은 ShedLock 기본 모양(작업 이름마다 한 행, 서버가 여러 대여도 한 번만 돌게).
CREATE TABLE shedlock (
    name       varchar(64)  NOT NULL,
    lock_until timestamptz  NOT NULL,
    locked_at  timestamptz  NOT NULL,
    locked_by  varchar(255) NOT NULL,

    CONSTRAINT shedlock_pkey PRIMARY KEY (name)
);

-- 실행 한 번 = 한 행. 결과가 비어 있으면 도는 중(시작한 지 30분이 넘었으면 중단된 실행)
CREATE TABLE batch_runs (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job         varchar(50)  NOT NULL,
    started_at  timestamptz  NOT NULL,
    finished_at timestamptz,
    processed   integer,
    result      varchar(10),
    error       varchar(500),

    CONSTRAINT batch_runs_result_check CHECK (result IN ('SUCCESS', 'FAILED')),
    CONSTRAINT batch_runs_finished_check CHECK ((result IS NULL) = (finished_at IS NULL))
);

CREATE INDEX batch_runs_job_started_idx ON batch_runs (job, started_at DESC);
