-- 약관 동의 기록 (FN-8). 덧붙이기만 한다. 약관 버전이 오르고 다시 동의를 받으면 새 버전 행이 더해진다.
-- 약관 종류 · 현재 버전은 코드(Terms)가 정한다.
CREATE TABLE terms_agreements (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id   bigint      NOT NULL,
    type      varchar(30) NOT NULL,
    version   varchar(20) NOT NULL,
    agreed_at timestamptz NOT NULL,

    CONSTRAINT terms_agreements_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT terms_agreements_type_check CHECK (type IN ('TERMS_OF_SERVICE', 'PRIVACY_POLICY', 'AGE_14')),
    CONSTRAINT terms_agreements_user_type_version_key UNIQUE (user_id, type, version)
);

-- 전역 프로필 사진 (FN-12). 붙인 공개 사진(USER_PROFILE)만 가리킨다. 비어 있으면 사진 없음.
ALTER TABLE users ADD COLUMN profile_photo_id bigint;
ALTER TABLE users ADD CONSTRAINT users_profile_photo_id_fkey
    FOREIGN KEY (profile_photo_id) REFERENCES photos (id);

-- 탈퇴를 마치면 프로필 사진도 남아 있으면 안 된다
ALTER TABLE users DROP CONSTRAINT users_withdrawn_anonymized_check;
ALTER TABLE users ADD CONSTRAINT users_withdrawn_anonymized_check
    CHECK (status <> 'WITHDRAWN'
        OR (nickname IS NULL AND bio IS NULL AND real_name IS NULL AND profile_photo_id IS NULL));
