-- 역할은 한 가지: 이름과 권한을 자유롭게 정하고 부원에게 준다 (FN-2)

-- 아무도 쓰지 않는 매니저 역할은 지운다
DELETE FROM club_roles r
WHERE r.member_user_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM club_memberships m WHERE m.club_id = r.club_id AND m.role_id = r.id);

-- 매니저 역할을 같은 이름과 권한의 보통 역할로. 같은 이름이 있으면 뒤에 2, 3을 붙인다
DO $$
DECLARE
    manager   record;
    candidate text;
    n         int;
BEGIN
    FOR manager IN SELECT id, club_id, name FROM club_roles WHERE member_user_id IS NOT NULL ORDER BY id LOOP
        candidate := manager.name;
        n := 1;
        WHILE EXISTS (SELECT 1 FROM club_roles
                      WHERE club_id = manager.club_id AND member_user_id IS NULL
                        AND lower(name COLLATE "C") = lower(candidate COLLATE "C")) LOOP
            n := n + 1;
            candidate := rtrim(left(manager.name, 19 - length(n::text))) || ' ' || n;
        END LOOP;
        UPDATE club_roles SET name = candidate, member_user_id = NULL, updated_at = now() WHERE id = manager.id;
    END LOOP;
END $$;
