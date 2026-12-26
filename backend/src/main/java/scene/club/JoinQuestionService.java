package scene.club;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.user.ProfileText;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 가입 질문 정하기 · 읽기와 신청 답 검사. 승인 필요 동아리만 묻는다 (바로 가입은 읽을 사람이 없다) */
@Service
public class JoinQuestionService {

    static final int MAX_QUESTIONS = 5;
    static final int MIN_OPTIONS = 2;
    static final int MAX_ANSWER = 200;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ClubRepository clubs;
    private final ClubAccess access;
    private final Clock clock;

    JoinQuestionService(JdbcClient jdbc, JsonMapper json, ClubRepository clubs, ClubAccess access, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clubs = clubs;
        this.access = access;
        this.clock = clock;
    }

    /** {@code questionId}가 없으면 새 질문 */
    record Input(@Nullable UUID questionId, String label, JoinQuestion.Kind kind, List<String> options,
            boolean required) {
    }

    /** 신청 화면이 물을 질문. 모집을 닫았거나 바로 가입이면 비어 있다. 부원 · 역할 관리 권한자는 늘 읽는다 */
    @NoClubPermission("아직 부원이 아닌 사람이 신청 화면에서 읽는다")
    @Transactional(readOnly = true)
    public MembershipQueryService.Items<JoinQuestion> questions(UUID clubId, long userId) {
        String stored = jdbc.sql("""
                        SELECT CASE WHEN (c.recruiting AND c.join_policy = 'APPROVAL')
                                         OR EXISTS (
                                             SELECT 1 FROM club_memberships m
                                             WHERE m.club_id = c.id AND m.user_id = :user AND m.status = 'ACTIVE'
                                               AND (c.owner_user_id = m.user_id
                                                    OR EXISTS (SELECT 1 FROM club_role_permissions p
                                                               WHERE p.role_id = m.role_id
                                                                 AND p.permission = 'MEMBER_MANAGE')))
                                    THEN c.join_questions::text ELSE '[]' END
                        FROM clubs c WHERE c.public_id = :club AND c.deleted_at IS NULL
                        """)
                .param("user", userId)
                .param("club", clubId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        return new MembershipQueryService.Items<>(parse(stored));
    }

    /** 통째로. 글 · 종류 · 보기가 그대로인 질문만 번호를 지킨다 */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public MembershipQueryService.Items<JoinQuestion> save(UUID clubId, long actorId, List<Input> inputs) {
        Club club = clubs.findForUpdateByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        List<JoinQuestion> before = of(club.getId());
        Set<UUID> kept = new HashSet<>();
        Set<String> labels = new HashSet<>();
        List<JoinQuestion> after = new ArrayList<>();
        for (Input input : inputs) {
            // 답은 질문 글과 함께 남으므로 글이 같으면 어느 질문의 답인지 알 수 없다
            if (!labels.add(input.label())) {
                throw invalid("questions", "'" + input.label() + "' 질문이 두 개 있어요. 하나를 지우거나 글을 바꿔 주세요");
            }
            boolean choice = input.kind() == JoinQuestion.Kind.CHOICE;
            List<String> options = choice ? input.options() : List.of();
            if (choice && (options.size() < MIN_OPTIONS || new HashSet<>(options).size() != options.size())) {
                throw invalid("questions", "보기는 서로 다르게 두 개 이상 적어 주세요");
            }
            UUID id = before.stream()
                    .filter(q -> q.questionId().equals(input.questionId())
                            && q.sameContent(input.label(), input.kind(), options))
                    .map(JoinQuestion::questionId)
                    .filter(kept::add)
                    .findFirst()
                    .orElseGet(UUID::randomUUID);
            after.add(new JoinQuestion(id, input.label(), input.kind(), options, input.required()));
        }
        jdbc.sql("UPDATE clubs SET join_questions = CAST(:questions AS jsonb), updated_at = :now WHERE id = :club")
                .param("questions", json.writeValueAsString(after))
                .param("now", Timestamp.from(clock.instant()))
                .param("club", club.getId())
                .update();
        return new MembershipQueryService.Items<>(after);
    }

    /**
     * 승인 필요 동아리에 낸 신청의 답을 저장할 글로. 동아리 행을 잡은 뒤 부른다.
     *
     * @param answers 답 칸을 모르는 옛 앱이면 없음
     * @return 물을 질문이 있었는데 옛 앱이라 묻지 못했으면 없음
     */
    @Nullable String check(long clubId, @Nullable Map<UUID, String> answers) {
        List<JoinQuestion> questions = of(clubId);
        if (answers == null) {
            return questions.isEmpty() ? "[]" : null;
        }
        List<JoinQuestion.Answer> checked = new ArrayList<>();
        Set<UUID> unknown = new HashSet<>(answers.keySet());
        for (JoinQuestion q : questions) {
            unknown.remove(q.questionId());
            String answer = ProfileText.clean(answers.get(q.questionId()));
            if (answer == null) {
                if (q.required()) {
                    throw new SceneException(ErrorCode.JOIN_QUESTIONS_CHANGED);
                }
                continue;
            }
            boolean ok = q.kind() == JoinQuestion.Kind.CHOICE ? q.options().contains(answer)
                    : answer.length() <= MAX_ANSWER && answer.chars().noneMatch(Character::isISOControl);
            if (!ok) {
                throw invalid("answers", "'" + q.label() + "' 답을 확인해 주세요");
            }
            checked.add(new JoinQuestion.Answer(q.label(), answer));
        }
        if (!unknown.isEmpty()) {
            throw new SceneException(ErrorCode.JOIN_QUESTIONS_CHANGED);
        }
        return json.writeValueAsString(checked);
    }

    List<JoinQuestion> parse(String stored) {
        return json.readValue(stored, new TypeReference<List<JoinQuestion>>() {
        });
    }

    List<JoinQuestion.Answer> parseAnswers(@Nullable String stored) {
        return stored == null ? List.of() : json.readValue(stored, new TypeReference<List<JoinQuestion.Answer>>() {
        });
    }

    private List<JoinQuestion> of(long clubId) {
        return parse(jdbc.sql("SELECT join_questions::text FROM clubs WHERE id = :club")
                .param("club", clubId)
                .query(String.class)
                .single());
    }

    private static SceneException invalid(String field, String reason) {
        return new SceneException(ErrorCode.VALIDATION_FAILED,
                Map.of("errors", List.of(Map.of("field", field, "reason", reason))));
    }
}
