-- 제공자 ID 토큰(애플)으로 로그인할 때 한 번 쓴 nonce. 같은 토큰을 다시 보내면 거절한다.
-- 토큰을 받아 주는 시간(발급 뒤 10분)이 지나면 쓸모가 없어, 새로 넣을 때 지난 행을 지운다 (일괄 처리 없음).
CREATE TABLE used_login_nonces (
    nonce_hash bytea       NOT NULL,
    expires_at timestamptz NOT NULL,

    CONSTRAINT used_login_nonces_pkey PRIMARY KEY (nonce_hash),
    CONSTRAINT used_login_nonces_nonce_hash_length_check CHECK (octet_length(nonce_hash) = 32)
);

CREATE INDEX used_login_nonces_expires_at_idx ON used_login_nonces (expires_at);
