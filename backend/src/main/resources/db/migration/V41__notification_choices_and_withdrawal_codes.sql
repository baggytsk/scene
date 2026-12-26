-- 알림 종류별 켜기 · 끄기, 탈퇴 본인 확인용 일회용 코드.
-- 더하기만 한다. 앞 서버는 purpose를 모르므로 되돌릴 때 코드를 비운다 (deploy/README.md)

-- 고른 것만 줄이 있다. 없으면 종류마다 정한 기본값
CREATE TABLE notification_choices (
    user_id   bigint      NOT NULL,
    category  varchar(30) NOT NULL,
    enabled   boolean     NOT NULL,
    -- 스크랩 마감 알림을 마지막으로 켠 시각. 꺼도 남긴다. 다른 종류는 비운다
    agreed_at timestamptz,

    CONSTRAINT notification_choices_pkey PRIMARY KEY (user_id, category),
    CONSTRAINT notification_choices_user_fkey FOREIGN KEY (user_id) REFERENCES users (id)
);

ALTER TABLE oauth_exchange_codes
    ADD COLUMN purpose varchar(20) NOT NULL DEFAULT 'LOGIN',
    ADD CONSTRAINT oauth_exchange_codes_purpose_check CHECK (purpose IN ('LOGIN', 'WITHDRAWAL'));
