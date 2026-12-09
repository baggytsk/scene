-- 앱 소셜 로그인의 일회용 코드. 콜백이 앱 주소(scene://auth?code=…)로 토큰 대신 이 코드를 보내고,
-- 앱이 자기 PKCE verifier와 함께 바꿔 간다 (RFC 8252). 1분 · 한 번만 쓰이고, 쓰면 지운다.
-- 만료된 행은 새 코드를 넣을 때 지운다 (일괄 처리 없음).
CREATE TABLE oauth_exchange_codes (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code_hash        bytea        NOT NULL,
    code_challenge   varchar(43)  NOT NULL,
    provider         varchar(10)  NOT NULL,
    provider_user_id varchar(255) NOT NULL,
    expires_at       timestamptz  NOT NULL,
    created_at       timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT oauth_exchange_codes_code_hash_key UNIQUE (code_hash),
    CONSTRAINT oauth_exchange_codes_code_hash_length_check CHECK (octet_length(code_hash) = 32),
    CONSTRAINT oauth_exchange_codes_code_challenge_length_check CHECK (char_length(code_challenge) = 43),
    CONSTRAINT oauth_exchange_codes_provider_check CHECK (provider IN ('KAKAO', 'NAVER', 'GOOGLE', 'APPLE'))
);

CREATE INDEX oauth_exchange_codes_expires_at_idx ON oauth_exchange_codes (expires_at);
