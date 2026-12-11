-- 역할 변경 기록 (FN-2: 역할 · 권한 변경은 누가 · 언제 · 무엇). 덧붙이기만 한다.
-- 역할은 공개 ID 복사로 가리킨다(외래 키 없음): 역할을 지워도 같은 역할의 만들기 · 바꾸기 · 지우기 기록이 이어진다.
CREATE TABLE club_role_history (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    club_id            bigint        NOT NULL,
    role_public_id     uuid          NOT NULL,
    action             varchar(10)   NOT NULL,
    actor_user_id      bigint        NOT NULL,
    name_before        varchar(20),
    name_after         varchar(20),
    permissions_before varchar(30)[],
    permissions_after  varchar(30)[],
    created_at         timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT club_role_history_club_id_fkey FOREIGN KEY (club_id) REFERENCES clubs (id),
    CONSTRAINT club_role_history_actor_user_id_fkey FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT club_role_history_action_check CHECK (action IN ('CREATED', 'UPDATED', 'DELETED'))
);

-- 동아리의 역할 기록 목록 (최근순 커서)
CREATE INDEX club_role_history_club_id_idx ON club_role_history (club_id, id DESC);

-- 동아리 삭제: 원래 소유자를 멤버십 이력에 남긴다
ALTER TABLE membership_history DROP CONSTRAINT membership_history_action_check;
ALTER TABLE membership_history
    ADD CONSTRAINT membership_history_action_check CHECK (action IN (
        'CREATED', 'APPLIED', 'APPROVED', 'AUTO_JOINED', 'REJECTED', 'CANCELED', 'EXPIRED',
        'LEFT', 'KICKED', 'ROLE_CHANGED', 'OWNER_TRANSFERRED', 'WITHDRAWN', 'CLUB_DELETED'));
