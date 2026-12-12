package scene.common.batch;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.common.web.RequestIdFilter;

/**
 * 일괄 처리 한 번을 {@code batch_runs}에 남긴다. 시작 행을 먼저 쓰고(작업과 별개로 커밋), 끝나면 건수 · 결과를 고친다.
 * 작업이 터지면 FAILED로 남기고 예외는 삼킨다 (다음 실행이 이어 한다). 실행 동안 로그에 {@code batch-} ID.
 * 작업 쪽 트랜잭션 밖에서 부른다.
 */
@Component
public class BatchRuns {

    private static final Logger log = LoggerFactory.getLogger(BatchRuns.class);
    private static final int ERROR_LENGTH = 500;

    private final JdbcClient jdbc;
    private final Clock clock;

    BatchRuns(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @param work 처리한 건수를 돌려준다 */
    public void run(String job, IntSupplier work) {
        MDC.put(RequestIdFilter.MDC_KEY, "batch-" + UUID.randomUUID().toString().substring(0, 8));
        try {
            long id = jdbc.sql("INSERT INTO batch_runs (job, started_at) VALUES (:job, :now) RETURNING id")
                    .param("job", job)
                    .param("now", Timestamp.from(clock.instant()))
                    .query(Long.class)
                    .single();
            try {
                int processed = work.getAsInt();
                finish(id, processed, "SUCCESS", null);
                log.info("일괄 처리 {} 끝: {}건", job, processed);
            } catch (RuntimeException e) {
                String error = e.getClass().getName() + ": " + e.getMessage();
                finish(id, null, "FAILED", error.length() > ERROR_LENGTH ? error.substring(0, ERROR_LENGTH) : error);
                log.error("일괄 처리 {} 실패", job, e);
            }
        } finally {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
    }

    /**
     * 짧은 주기로 자주 도는 작업(푸시 발송 · 예약 10분 전 알림)용. 처리한 건이 있거나 터졌을 때만 행을 남긴다
     * (몇 초마다 빈 행이 쌓이지 않게). 작업이 끝난 뒤 시작 · 끝 시각을 함께 쓴다.
     */
    public void runIfAny(String job, IntSupplier work) {
        MDC.put(RequestIdFilter.MDC_KEY, "batch-" + UUID.randomUUID().toString().substring(0, 8));
        Timestamp started = Timestamp.from(clock.instant());
        try {
            int processed = work.getAsInt();
            if (processed > 0) {
                record(job, started, processed, "SUCCESS", null);
                log.info("일괄 처리 {} 끝: {}건", job, processed);
            }
        } catch (RuntimeException e) {
            String error = e.getClass().getName() + ": " + e.getMessage();
            record(job, started, null, "FAILED", error.length() > ERROR_LENGTH ? error.substring(0, ERROR_LENGTH) : error);
            log.error("일괄 처리 {} 실패", job, e);
        } finally {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
    }

    private void record(String job, Timestamp started, Integer processed, String result, String error) {
        jdbc.sql("""
                        INSERT INTO batch_runs (job, started_at, finished_at, processed, result, error)
                        VALUES (:job, :started, :now, :processed, :result, :error)
                        """)
                .param("job", job)
                .param("started", started)
                .param("now", Timestamp.from(clock.instant()))
                .param("processed", processed)
                .param("result", result)
                .param("error", error)
                .update();
    }

    private void finish(long id, Integer processed, String result, String error) {
        jdbc.sql("""
                        UPDATE batch_runs SET finished_at = :now, processed = :processed, result = :result, error = :error
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(clock.instant()))
                .param("processed", processed)
                .param("result", result)
                .param("error", error)
                .param("id", id)
                .update();
    }
}
