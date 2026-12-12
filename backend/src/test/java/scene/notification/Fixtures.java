package scene.notification;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** 알림 테스트용 동아리 · 공간 · 예약을 SQL로 바로 만든다 (API 규칙은 각 기능 테스트가 본다) */
public record Fixtures(JdbcTemplate jdbc, TransactionTemplate tx) {

    /** 소유자 한 명이 활동 부원인 동아리 */
    public long club(String name, long owner) {
        return tx.execute(s -> {
            long id = jdbc.queryForObject("""
                    INSERT INTO clubs (type, name, region, owner_user_id, owner_status, join_policy)
                    VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE', 'APPROVAL') RETURNING id""", Long.class,
                    name, owner);
            long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, '멤버') RETURNING id",
                    Long.class, id);
            jdbc.update("UPDATE clubs SET default_join_role_id = ? WHERE id = ?", role, id);
            join(id, owner);
            return id;
        });
    }

    public void join(long club, long user) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT ?, ?, 'ACTIVE', default_join_role_id, now() FROM clubs WHERE id = ?""", club, user, club);
    }

    public long resource(long club, String name) {
        return jdbc.queryForObject("INSERT INTO resources (club_id, kind, name) VALUES (?, 'SPACE', ?) RETURNING id",
                Long.class, club, name);
    }

    /** 1시간 확정 예약. 만든 시각은 시작 하루 전 */
    public long reservation(long club, long resource, long owner, Instant startsAt) {
        return jdbc.queryForObject("""
                INSERT INTO reservations (club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                                          starts_at, ends_at, decided_by_user_id, decided_at, created_at)
                VALUES (?, ?, 'RESERVATION', 'CONFIRMED', ?, ?, ?, ?, ?, now(), ?) RETURNING id""", Long.class,
                club, resource, owner, owner, Timestamp.from(startsAt),
                Timestamp.from(startsAt.plus(Duration.ofHours(1))), owner,
                Timestamp.from(startsAt.minus(Duration.ofDays(1))));
    }

    public void participant(long club, long reservation, long user) {
        jdbc.update("INSERT INTO reservation_participants (club_id, reservation_id, user_id) VALUES (?, ?, ?)",
                club, reservation, user);
    }
}
