package scene.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;

/**
 * 행사가 끝나고 30일 지난 신청자 정보(연락처 · 소속 · 입금자명 · 답)와 입금 계좌를 비운다 (신청할 때 동의받은 보유 기간).
 * 취소하거나 지운 행사는 그날부터 센다. 신청 기록 행은 남는다. 명단 화면은 같은 기준({@link EventRosterService#purged})으로 이미 가린다.
 */
@Component
public class ApplicantInfoCleanupJob {

    static final String JOB = "applicant-info-cleanup";
    static final int CHUNK = 1000;

    /** LEAST는 빈 값을 빼고 고른다: 취소 · 지우기가 없으면 끝나는 때 */
    private static final String DUE_EVENTS =
            "SELECT id FROM events WHERE LEAST(last_ends_at, canceled_at, deleted_at) <= :cutoff";

    private final JdbcClient jdbc;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final Clock clock;

    ApplicantInfoCleanupJob(JdbcClient jdbc, BatchRuns batchRuns, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.clock = clock;
    }

    /** 매일 04:55 (서울) */
    @Scheduled(cron = "0 55 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    int cleanAll() {
        Instant now = clock.instant();
        Timestamp cutoff = Timestamp.from(now.minus(EventRosterService.KEEP));
        int total = 0;
        int done;
        do {
            done = tx.execute(s -> jdbc.sql("""
                            UPDATE event_applications
                            SET contact = NULL, affiliation = NULL, depositor_name = NULL, answers = NULL, purged_at = :now
                            WHERE id IN (SELECT id FROM event_applications
                                         WHERE purged_at IS NULL AND event_id IN (%s) LIMIT :limit)
                            """.formatted(DUE_EVENTS))
                    .param("now", Timestamp.from(now))
                    .param("cutoff", cutoff)
                    .param("limit", CHUNK)
                    .update());
            total += done;
        } while (done == CHUNK);
        total += tx.execute(s -> jdbc.sql("""
                        UPDATE event_application_forms
                        SET bank_name = NULL, account_number = NULL, account_holder = NULL
                        WHERE bank_name IS NOT NULL AND event_id IN (%s)
                        """.formatted(DUE_EVENTS))
                .param("cutoff", cutoff)
                .update());
        return total;
    }
}
