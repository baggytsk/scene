package scene.club;

/**
 * 동아리의 마지막 활동: 글을 올리거나 연습실을 예약한 가장 최근 시각, 없으면 동아리를 만든 때.
 * 정기 예약은 만든 때만 센다 (회차는 새벽 작업이 만든다). 누가 무엇을 했는지는 어디에도 주지 않는다
 */
final class ClubActivity {

    /** {@code clubs c}의 한 값. {@code :asOf}보다 뒤의 활동은 세지 않는다 */
    static final String LAST_ACTIVE_AT = """
            greatest(c.created_at,
                     (SELECT ap.created_at FROM posts ap
                      WHERE ap.club_id = c.id AND ap.deleted_at IS NULL AND ap.created_at <= :asOf
                      ORDER BY ap.id DESC LIMIT 1),
                     (SELECT ar.created_at FROM reservations ar
                      JOIN resources rs ON rs.id = ar.resource_id AND rs.kind = 'SPACE'
                      WHERE ar.club_id = c.id AND ar.kind = 'RESERVATION' AND ar.recurrence_id IS NULL
                        AND ar.created_at <= :asOf
                      ORDER BY ar.created_at DESC LIMIT 1),
                     (SELECT max(rr.created_at) FROM recurring_reservations rr
                      WHERE rr.club_id = c.id AND rr.created_at <= :asOf))""";

    private ClubActivity() {
    }
}
