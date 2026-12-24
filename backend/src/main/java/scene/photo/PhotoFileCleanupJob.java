package scene.photo;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/**
 * 지운 사진과 올리고 붙이지 않은 사진의 파일을 저장소에서 지운다. <b>되돌릴 수 없다.</b>
 *
 * <p>붙이지 않은 사진은 24시간({@link PhotoService#USE_WINDOW})이 지나면 붙일 수 없으므로 25시간 뒤에는 쓰는 곳이 없다.
 * 사진 행은 글 · 행사 행이 가리켜서 남기고 {@code files_deleted_at}만 찍는다. 파일을 하나라도 못 지운 사진은 비워 두어
 * 다음 날 다시 한다. 처리하지 않은 신고의 사본에 든 사진은 판단할 수 있게 처리할 때까지 남긴다. 모은 행사의 포스터는 권리자가 내려 달라고 한 것일 수 있어 남기지 않는다 (저장소의 지우기는 없는 파일에도 성공한다).
 */
@Component
public class PhotoFileCleanupJob {

    static final String JOB = "photo-file-cleanup";
    static final Duration TEMP_KEEP = Duration.ofHours(25);
    static final int CHUNK = 200;
    /** 저장소가 통째로 안 되는 날 끝까지 두드리지 않게 */
    static final int STOP_AFTER_FAILURES = 10;

    private static final Logger log = LoggerFactory.getLogger(PhotoFileCleanupJob.class);

    private final JdbcClient jdbc;
    private final ObjectProvider<PhotoStorage> storage;
    private final BatchRuns batchRuns;
    private final Clock clock;

    PhotoFileCleanupJob(JdbcClient jdbc, ObjectProvider<PhotoStorage> storage, BatchRuns batchRuns, Clock clock) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    /** 매일 05:10 (서울): 사진을 지운 사진으로 바꾸는 작업들(04:40 · 04:50)이 끝난 뒤 */
    @Scheduled(cron = "0 10 5 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    private record Target(long id, UUID publicId) {
    }

    int cleanAll() {
        PhotoStorage store = storage.getIfAvailable();
        if (store == null) {
            return 0;
        }
        Instant now = clock.instant();
        int done = 0;
        int failed = 0;
        long after = 0;
        List<Target> targets;
        do {
            targets = next(after, now);
            for (Target target : targets) {
                after = target.id();
                if (deleteFiles(store, target.publicId())) {
                    jdbc.sql("UPDATE photos SET files_deleted_at = :now WHERE id = :id")
                            .param("now", Timestamp.from(now))
                            .param("id", target.id())
                            .update();
                    done++;
                } else if (++failed == STOP_AFTER_FAILURES) {
                    throw new IllegalStateException("사진 파일 " + done + "장 지움, 실패가 많아 멈춤");
                }
            }
        } while (targets.size() == CHUNK);
        if (failed > 0) {
            throw new IllegalStateException("사진 파일 " + done + "장 지움, 실패 " + failed + "장");
        }
        return done;
    }

    private List<Target> next(long after, Instant now) {
        return jdbc.sql("""
                        SELECT id, public_id FROM photos
                        WHERE id > :after AND files_deleted_at IS NULL
                          AND (status = 'DELETED' OR (status = 'TEMP' AND created_at <= :cutoff))
                          AND NOT EXISTS (SELECT 1 FROM reports r
                                          WHERE r.status = 'OPEN' AND photos.id = ANY (r.snapshot_photo_ids)
                                            AND NOT EXISTS (SELECT 1 FROM event_photos ep JOIN events e ON e.id = ep.event_id
                                                            WHERE ep.photo_id = photos.id AND e.host_name IS NOT NULL))
                        ORDER BY id LIMIT :limit
                        """)
                .param("after", after)
                .param("cutoff", Timestamp.from(now.minus(TEMP_KEEP)))
                .param("limit", CHUNK)
                .query((rs, n) -> new Target(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .list();
    }

    static boolean deleteFiles(PhotoStorage store, UUID photo) {
        try {
            for (PhotoKeys.Variant variant : PhotoKeys.Variant.values()) {
                store.delete(PhotoKeys.temp(photo, variant));
                store.delete(PhotoKeys.published(photo, variant));
                store.delete(PhotoKeys.internal(photo, variant));
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("사진 파일 지우기 실패 {}", photo, e);
            return false;
        }
    }
}
