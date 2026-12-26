-- 권한 나누기 · 운영진 표시 · 매니저 (FN-2)

-- 1. 권한 둘: 공간 관리에서 물품 관리를, 공지 작성에서 게시글 관리를 나눈다
ALTER TABLE club_role_permissions
    DROP CONSTRAINT club_role_permissions_permission_check,
    ADD CONSTRAINT club_role_permissions_permission_check CHECK (permission IN (
        'POST_WRITE', 'RESERVATION_CREATE', 'NOTICE_MANAGE', 'POST_MANAGE', 'RESERVATION_APPROVE',
        'RESOURCE_MANAGE', 'ITEM_MANAGE', 'MEMBER_MANAGE', 'CLUB_MANAGE'));

-- 지금 할 수 있는 일이 그대로 남게, 부모 권한이 있던 역할에만 짝을 넣는다. 사람이 바꾼 것이 아니라 기록하지 않는다
INSERT INTO club_role_permissions (role_id, permission)
SELECT role_id, CASE permission WHEN 'RESOURCE_MANAGE' THEN 'ITEM_MANAGE' ELSE 'POST_MANAGE' END
FROM club_role_permissions
WHERE permission IN ('RESOURCE_MANAGE', 'NOTICE_MANAGE');

-- 2. 역할의 종류
ALTER TABLE club_roles
    -- 동아리마다 하나인 운영진 역할. 이름을 바꿀 수 있어 이름으로는 못 알아본다
    ADD COLUMN staff          boolean NOT NULL DEFAULT false,
    -- 비면 함께 쓰는 역할, 있으면 그 사람만 쓰는 매니저 역할
    ADD COLUMN member_user_id bigint,
    ADD CONSTRAINT club_roles_staff_shared_check CHECK (NOT (staff AND member_user_id IS NOT NULL)),
    ADD CONSTRAINT club_roles_member_fkey FOREIGN KEY (club_id, member_user_id)
        REFERENCES club_memberships (club_id, user_id);

CREATE UNIQUE INDEX club_roles_staff_key ON club_roles (club_id) WHERE staff;
CREATE UNIQUE INDEX club_roles_member_key ON club_roles (club_id, member_user_id) WHERE member_user_id IS NOT NULL;
-- 탈퇴를 마칠 때 그 회원의 매니저 역할을 모든 동아리에서 찾는다
CREATE INDEX club_roles_member_user_id_idx ON club_roles (member_user_id) WHERE member_user_id IS NOT NULL;

-- 같은 이름 금지는 함께 쓰는 역할끼리만. 매니저는 이름이 같아도 된다
DROP INDEX club_roles_club_name_key;
CREATE UNIQUE INDEX club_roles_club_name_key ON club_roles (club_id, lower(name COLLATE "C"))
    WHERE member_user_id IS NULL;

-- 3. 운영진 표시. 동아리를 만들 때 생긴 셋(운영진 → 멤버 → 뷰어)은 만들기 기록이 없다.
-- 셋이 모두 남아 있으면 첫 줄이 운영진이고, 이름이나 권한을 바꿨어도 맞는다. 하나라도 지운 동아리는 표시하지 않는다
UPDATE club_roles r SET staff = true
FROM (SELECT b.club_id, min(b.id) AS id
      FROM club_roles b
      WHERE NOT EXISTS (SELECT 1 FROM club_role_history h WHERE h.role_public_id = b.public_id AND h.action = 'CREATED')
      GROUP BY b.club_id HAVING count(*) = 3) base
WHERE r.id = base.id;

-- 4. 누구의 매니저 역할인지. 탈퇴를 마치면 비운다
ALTER TABLE club_role_history
    ADD COLUMN member_user_id bigint,
    ADD CONSTRAINT club_role_history_member_user_id_fkey FOREIGN KEY (member_user_id) REFERENCES users (id);
CREATE INDEX club_role_history_member_user_id_idx ON club_role_history (member_user_id) WHERE member_user_id IS NOT NULL;
