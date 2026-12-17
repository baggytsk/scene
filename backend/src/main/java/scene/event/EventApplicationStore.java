package scene.event;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 신청 양식 · 종류 · 신청 표 읽기 · 쓰기 (JDBC). 부르는 쪽이 행사 행을 먼저 잠근다
 * (양식 저장은 {@code FOR UPDATE}, 신청 · 본인 취소는 {@code FOR SHARE}).
 */
@Component
class EventApplicationStore {

    /** 동의한 제3자 제공 문구의 판. 앱이 같은 판의 문구를 보여 준다 (바꾸면 앱 문구도 같이) */
    static final String CONSENT_VERSION = "2026-12";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    EventApplicationStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ── 양식 ──

    /** DB에 둔 질문 모양 (`id` · `label` · `kind` · `options` · `required`) */
    private record StoredQuestion(UUID id, String label, ApplicationForm.QuestionKind kind, List<String> options,
            boolean required) {
    }

    Optional<ApplicationForm> form(long eventId) {
        return jdbc.sql("""
                        SELECT closes_at, collect_contact, collect_affiliation, questions::text AS questions,
                               bank_name, account_number, account_holder
                        FROM event_application_forms WHERE event_id = :event
                        """)
                .param("event", eventId)
                .query((rs, n) -> {
                    String bank = rs.getString("bank_name");
                    return new ApplicationForm(EventStore.nullableInstant(rs, "closes_at"),
                            rs.getBoolean("collect_contact"), rs.getBoolean("collect_affiliation"),
                            questions(rs.getString("questions")),
                            bank == null ? null : new ApplicationForm.BankAccount(bank, rs.getString("account_number"),
                                    rs.getString("account_holder")));
                })
                .optional();
    }

    private List<ApplicationForm.Question> questions(String stored) {
        return json.readValue(stored, new TypeReference<List<StoredQuestion>>() {
                }).stream()
                .map(q -> new ApplicationForm.Question(q.id(), q.label(), q.kind(), q.options(), q.required()))
                .toList();
    }

    void saveForm(long eventId, ApplicationForm form, Instant now) {
        String questions = json.writeValueAsString(form.questions().stream()
                .map(q -> new StoredQuestion(q.questionId(), q.label(), q.kind(), q.options(), q.required()))
                .toList());
        ApplicationForm.BankAccount account = form.account();
        jdbc.sql("""
                        INSERT INTO event_application_forms (event_id, closes_at, collect_contact, collect_affiliation,
                                                             questions, bank_name, account_number, account_holder,
                                                             created_at, updated_at)
                        VALUES (:event, :closesAt, :contact, :affiliation, CAST(:questions AS jsonb), :bank, :number,
                                :holder, :now, :now)
                        ON CONFLICT (event_id) DO UPDATE
                        SET closes_at = EXCLUDED.closes_at, collect_contact = EXCLUDED.collect_contact,
                            collect_affiliation = EXCLUDED.collect_affiliation, questions = EXCLUDED.questions,
                            bank_name = EXCLUDED.bank_name, account_number = EXCLUDED.account_number,
                            account_holder = EXCLUDED.account_holder, updated_at = EXCLUDED.updated_at
                        """)
                .param("event", eventId)
                .param("closesAt", form.closesAt() == null ? null : Timestamp.from(form.closesAt()))
                .param("contact", form.collectContact())
                .param("affiliation", form.collectAffiliation())
                .param("questions", questions)
                .param("bank", account == null ? null : account.bankName())
                .param("number", account == null ? null : account.accountNumber())
                .param("holder", account == null ? null : account.accountHolder())
                .param("now", Timestamp.from(now))
                .update();
    }

    // ── 종류 ──

    /** 지우지 않은 종류, 보이는 순서대로 */
    List<ApplicationForm.Ticket> tickets(long eventId) {
        return jdbc.sql("""
                        SELECT id, public_id, name, price, capacity, applied_count FROM event_ticket_types
                        WHERE event_id = :event AND deleted_at IS NULL ORDER BY position, id
                        """)
                .param("event", eventId)
                .query((rs, n) -> ticket(rs))
                .list();
    }

    private static ApplicationForm.Ticket ticket(ResultSet rs) throws SQLException {
        Integer capacity = rs.getObject("capacity", Integer.class);
        return new ApplicationForm.Ticket(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                rs.getString("name"), rs.getInt("price"), capacity, rs.getInt("applied_count"));
    }

    void insertTicket(long eventId, int position, String name, int price, @Nullable Integer capacity, Instant now) {
        jdbc.sql("""
                        INSERT INTO event_ticket_types (event_id, position, name, price, capacity, created_at)
                        VALUES (:event, :position, :name, :price, :capacity, :now)
                        """)
                .param("event", eventId)
                .param("position", position)
                .param("name", name)
                .param("price", price)
                .param("capacity", capacity)
                .param("now", Timestamp.from(now))
                .update();
    }

    void updateTicket(long ticketId, int position, String name, int price, @Nullable Integer capacity) {
        jdbc.sql("""
                        UPDATE event_ticket_types SET position = :position, name = :name, price = :price,
                                                      capacity = :capacity
                        WHERE id = :id
                        """)
                .param("id", ticketId)
                .param("position", position)
                .param("name", name)
                .param("price", price)
                .param("capacity", capacity)
                .update();
    }

    /** 양식에서 뺀 종류: 신청 기록(취소 포함)이 있으면 지운 표시, 없으면 행을 지운다 */
    void removeTicket(long ticketId, Instant now) {
        boolean used = jdbc.sql("SELECT EXISTS (SELECT 1 FROM event_applications WHERE ticket_type_id = :id)")
                .param("id", ticketId)
                .query(Boolean.class)
                .single();
        if (used) {
            jdbc.sql("UPDATE event_ticket_types SET deleted_at = :now WHERE id = :id")
                    .param("id", ticketId)
                    .param("now", Timestamp.from(now))
                    .update();
        } else {
            jdbc.sql("DELETE FROM event_ticket_types WHERE id = :id")
                    .param("id", ticketId)
                    .update();
        }
    }

    /** 정원 안에서 한 자리 잡기. 찼거나 지운 종류면 거짓 */
    boolean take(long ticketId) {
        return jdbc.sql("""
                        UPDATE event_ticket_types SET applied_count = applied_count + 1
                        WHERE id = :id AND deleted_at IS NULL AND (capacity IS NULL OR applied_count < capacity)
                        """)
                .param("id", ticketId)
                .update() == 1;
    }

    void release(long ticketId) {
        jdbc.sql("UPDATE event_ticket_types SET applied_count = applied_count - 1 WHERE id = :id")
                .param("id", ticketId)
                .update();
    }

    // ── 신청 ──

    /** 지금 신청 중인 사람이 있나 (지우기 · 신청 방식 바꾸기 · 양식 잠금) */
    boolean hasApplicants(long eventId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM event_applications WHERE event_id = :event AND status = 'APPLIED')")
                .param("event", eventId)
                .query(Boolean.class)
                .single();
    }

    /** 신청 중인 활동 회원 (행사 취소 · 일시 변경 알림) */
    List<Long> applicants(long eventId) {
        return jdbc.sql("""
                        SELECT a.user_id FROM event_applications a JOIN users u ON u.id = a.user_id
                        WHERE a.event_id = :event AND a.status = 'APPLIED' AND u.status = 'ACTIVE'
                        """)
                .param("event", eventId)
                .query(Long.class)
                .list();
    }

    /** 유료 종류가 있나 (행사 '유료'를 끌 수 없게) */
    boolean hasPaidTicket(long eventId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM event_ticket_types
                                       WHERE event_id = :event AND deleted_at IS NULL AND price > 0)
                        """)
                .param("event", eventId)
                .query(Boolean.class)
                .single();
    }

    /** 이 사람이 이 행사에 만든 신청 행 수 (취소 포함) */
    int rowCount(long eventId, long userId) {
        return jdbc.sql("SELECT count(*) FROM event_applications WHERE event_id = :event AND user_id = :user")
                .param("event", eventId)
                .param("user", userId)
                .query(Integer.class)
                .single();
    }

    /** 신청 중인 내 신청 */
    record Mine(long id, UUID publicId, long ticketId, UUID ticketPublicId, int price) {
    }

    Optional<Mine> mine(long eventId, long userId, boolean lock) {
        return jdbc.sql("""
                        SELECT a.id, a.public_id, a.ticket_type_id, t.public_id AS ticket_public_id, a.price
                        FROM event_applications a JOIN event_ticket_types t ON t.id = a.ticket_type_id
                        WHERE a.event_id = :event AND a.user_id = :user AND a.status = 'APPLIED'
                        """ + (lock ? " FOR UPDATE OF a" : ""))
                .param("event", eventId)
                .param("user", userId)
                .query((rs, n) -> new Mine(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                        rs.getLong("ticket_type_id"), rs.getObject("ticket_public_id", UUID.class),
                        rs.getInt("price")))
                .optional();
    }

    /** 새 신청 행. 켜지 않은 항목 · 무료 신청의 입금자명은 비워서 받는다 */
    UUID insert(long eventId, long ticketId, long userId, int price, @Nullable String contact,
            @Nullable String affiliation, @Nullable String depositorName, Map<String, String> answers, Instant now) {
        return jdbc.sql("""
                        INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, contact, affiliation,
                                                        depositor_name, answers, consent_version, applied_at)
                        VALUES (:event, :ticket, :user, :price, :contact, :affiliation, :depositor,
                                CAST(:answers AS jsonb), :consent, :now)
                        RETURNING public_id
                        """)
                .param("event", eventId)
                .param("ticket", ticketId)
                .param("user", userId)
                .param("price", price)
                .param("contact", contact)
                .param("affiliation", affiliation)
                .param("depositor", depositorName)
                .param("answers", json.writeValueAsString(answers))
                .param("consent", CONSENT_VERSION)
                .param("now", Timestamp.from(now))
                .query(UUID.class)
                .single();
    }

    void cancel(long applicationId, String reason, Instant now) {
        jdbc.sql("""
                        UPDATE event_applications SET status = 'CANCELED', cancel_reason = :reason, canceled_at = :now
                        WHERE id = :id
                        """)
                .param("id", applicationId)
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .update();
    }
}
