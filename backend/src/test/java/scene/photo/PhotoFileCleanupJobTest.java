package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 지운 사진 · 붙이지 않은 사진의 파일 정리 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class PhotoFileCleanupJobTest {

    @Autowired
    PhotoFileCleanupJob job;
    @Autowired
    InMemoryPhotoStorage storage;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    MutableClock clock;

    private long owner;

    @BeforeEach
    void setUp() {
        storage.reset();
        UUID user = TestUsers.create(jdbc, tx, UserStatus.ACTIVE);
        owner = jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, user);
    }

    @Test
    void 지운_사진과_25시간_지난_임시_사진만_파일을_지우고_행은_남긴다() {
        UUID deleted = photo("DELETED", Duration.ofHours(1));
        UUID oldTemp = photo("TEMP", Duration.ofHours(25));
        UUID newTemp = photo("TEMP", Duration.ofHours(25).minusSeconds(1));
        UUID used = photo("IN_USE", Duration.ofDays(400));

        assertThat(job.cleanAll()).isEqualTo(2);
        assertThat(storage.keys()).noneMatch(k -> k.contains(deleted.toString()) || k.contains(oldTemp.toString()))
                .anyMatch(k -> k.contains(newTemp.toString()));
        assertThat(storage.keys().stream().filter(k -> k.contains(used.toString()))).hasSize(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM photos", Integer.class)).isEqualTo(4);
        assertThat(job.cleanAll()).isZero();
    }

    @Test
    void 파일을_못_지운_사진은_다음_날_다시_한다() {
        UUID broken = photo("DELETED", Duration.ofHours(1));
        UUID fine = photo("DELETED", Duration.ofHours(1));
        storage.failDelete(PhotoKeys.internal(broken, PhotoKeys.Variant.THUMB));

        job.run();
        assertThat(cleaned(broken)).isFalse();
        assertThat(cleaned(fine)).isTrue();
        assertThat(jdbc.queryForObject("SELECT result FROM batch_runs", String.class)).isEqualTo("FAILED");

        storage.failDelete(null);
        assertThat(job.cleanAll()).isEqualTo(1);
        assertThat(storage.keys()).isEmpty();
    }

    @Test
    void 처리하지_않은_신고의_사본_사진은_처리할_때까지_남긴다() {
        UUID photo = photo("DELETED", Duration.ofHours(1));
        jdbc.update("""
                INSERT INTO reports (reporter_user_id, target_type, target_id, target_user_id, reason, snapshot_text,
                                     snapshot_photo_ids)
                SELECT ?, 'EVENT', 1, ?, 'SPAM', '사본', ARRAY[id] FROM photos""", owner, owner);

        assertThat(job.cleanAll()).isZero();
        jdbc.update("UPDATE reports SET status = 'DISMISSED', handled_at = now(), handled_by_user_id = ?", owner);

        assertThat(job.cleanAll()).isEqualTo(1);
        assertThat(cleaned(photo)).isTrue();
    }

    private boolean cleaned(UUID photo) {
        return jdbc.queryForObject("SELECT files_deleted_at IS NOT NULL FROM photos WHERE public_id = ?", Boolean.class, photo);
    }

    private UUID photo(String status, Duration age) {
        Timestamp created = Timestamp.from(clock.instant().minus(age));
        UUID id = jdbc.queryForObject("""
                INSERT INTO photos (owner_user_id, purpose, visibility, status, width, height, created_at, used_at)
                VALUES (?, 'EVENT', 'PUBLIC', ?, 10, 10, ?, ?) RETURNING public_id""", UUID.class, owner, status, created,
                status.equals("TEMP") ? null : created);
        for (PhotoKeys.Variant variant : PhotoKeys.Variant.values()) {
            storage.put(PhotoKeys.temp(id, variant), new byte[1]);
            storage.put(PhotoKeys.published(id, variant), new byte[1]);
            storage.put(PhotoKeys.internal(id, variant), new byte[1]);
        }
        return id;
    }
}
