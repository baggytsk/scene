package scene.photo;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import scene.club.RequiresClubMember;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 올리기와 붙이기. 올리기는 트랜잭션 없이(처리 · 저장소는 DB 연결을 잡지 않고), 행 저장만 짧게 커밋한다.
 * 붙이기는 부르는 쪽 트랜잭션 안에서, 그 쪽의 검증이 모두 끝난 뒤 마지막 단계로 부른다.
 */
@Service
public class PhotoService {

    private static final Logger log = LoggerFactory.getLogger(PhotoService.class);

    /** 올린 뒤 이 시간 안에만 붙일 수 있다. 정리 일괄 처리는 이보다 길게(25시간) 기다린다 */
    public static final Duration USE_WINDOW = Duration.ofHours(24);
    /** 동시에 디코딩 · 재인코딩하는 사진 수 (메모리) */
    static final int PROCESSING_SLOTS = 2;
    static final Duration PROCESSING_WAIT = Duration.ofSeconds(5);

    private final ImageProcessor processor;
    private final PhotoRepository photos;
    private final ObjectProvider<PhotoStorage> storage;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate newTransaction;
    private final Semaphore processing = new Semaphore(PROCESSING_SLOTS, true);

    PhotoService(ImageProcessor processor, PhotoRepository photos, ObjectProvider<PhotoStorage> storage,
            JdbcClient jdbc, Clock clock, PlatformTransactionManager transactions) {
        this.processor = processor;
        this.photos = photos;
        this.storage = storage;
        this.jdbc = jdbc;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactions);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 다시 저장한 두 벌을 {@code temp/}에 두고 TEMP 행을 만든다. 공개 ID를 돌려준다 */
    public UUID upload(long ownerUserId, PhotoPurpose purpose, byte[] input) {
        if (purpose.visibility() != PhotoVisibility.PUBLIC) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        return store(input, purpose, processed -> Photo.publicTemp(ownerUserId, purpose, processed.width(),
                processed.height(), clock.instant()));
    }

    /** 동아리 내부 사진. 글쓰기 권한은 붙일 때 그 기능이 본다 */
    @RequiresClubMember
    public UUID uploadToClub(UUID clubId, long ownerUserId, PhotoPurpose purpose, byte[] input) {
        if (purpose.visibility() != PhotoVisibility.CLUB) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        long club = jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", clubId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        return store(input, purpose, processed -> Photo.clubTemp(ownerUserId, club, purpose, processed.width(),
                processed.height(), clock.instant()));
    }

    private UUID store(byte[] input, PhotoPurpose purpose, Function<ImageProcessor.Processed, Photo> toRow) {
        PhotoStorage store = storage.getIfAvailable();
        if (store == null) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        ImageProcessor.Processed processed = processWithSlot(input, purpose == PhotoPurpose.EVENT);

        Photo photo = photos.save(toRow.apply(processed));
        UUID publicId = photo.publicId();
        try {
            store.put(PhotoKeys.temp(publicId, PhotoKeys.Variant.DISPLAY), processed.display());
            store.put(PhotoKeys.temp(publicId, PhotoKeys.Variant.THUMB), processed.thumb());
        } catch (RuntimeException e) {
            log.warn("사진 저장 실패 {}", publicId, e);
            for (PhotoKeys.Variant variant : PhotoKeys.Variant.values()) {
                try {
                    store.delete(PhotoKeys.temp(publicId, variant));
                } catch (RuntimeException ignored) {
                    log.warn("실패한 사진 파일 지우기 실패 {} {}", publicId, variant);
                }
            }
            try {
                photos.deleteById(photo.id());
            } catch (RuntimeException deleteFailed) {
                // TEMP 행으로 남고 정리 일괄 처리가 지운다
                log.warn("실패한 사진 행 지우기 실패 {}", publicId, deleteFailed);
            }
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return publicId;
    }

    /**
     * 붙여 쓰던 사진을 뗀다 (프로필 사진 바꾸기 · 빼기). 부르는 쪽 트랜잭션 안에서 {@code DELETED} 표시만 하고
     * 파일은 정리 일괄 처리가 지운다: 되돌려져도 프로필이 없는 파일을 가리키지 않게.
     */
    public void discard(long photoId, long ownerUserId) {
        jdbc.sql("UPDATE photos SET status = 'DELETED' WHERE id = :id AND owner_user_id = :owner AND status = 'IN_USE'")
                .param("id", photoId)
                .param("owner", ownerUserId)
                .update();
    }

    /**
     * 동아리 대표 사진을 뗀다 (바꾸기 · 빼기). 지울 사진은 요청 값이 아니라 그 동아리의 {@code cover_photo_id}에서만 읽는다.
     * 대표 사진은 동아리 것이라 올린 사람을 보지 않는다 (바꾸는 운영진이 처음 올린 사람과 다를 수 있다). 권한은 부르는 쪽이 봤다.
     * 동아리의 대표 사진 칸을 바꾸기 전에 부른다.
     */
    public void discardClubCover(long clubId) {
        jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE id = (SELECT cover_photo_id FROM clubs WHERE id = :club)
                          AND purpose = 'CLUB_COVER' AND status = 'IN_USE'
                        """)
                .param("club", clubId)
                .update();
    }

    /**
     * 행사에서 빠진 포스터를 뗀다. 지울 사진은 그 행사의 {@code event_photos}에 있는 것만 (요청 값을 믿지 않는다).
     * 올린 사람을 보지 않는다: 동아리 행사는 고치는 운영진이 처음 올린 사람과 다를 수 있다. 권한은 부르는 쪽이 봤다.
     * {@code event_photos} 행을 지우기 전에 부른다. {@code filesNow}면 커밋 뒤 파일도 바로 지운다.
     */
    public void discardEventPhotos(long eventId, Collection<Long> photoIds, boolean filesNow) {
        if (photoIds.isEmpty()) {
            return;
        }
        List<UUID> discarded = jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE id IN (SELECT photo_id FROM event_photos WHERE event_id = :event AND photo_id IN (:ids))
                          AND purpose = 'EVENT' AND status = 'IN_USE'
                        RETURNING public_id
                        """)
                .param("event", eventId)
                .param("ids", photoIds)
                .query(UUID.class)
                .list();
        if (filesNow && !discarded.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteFilesNow(discarded);
                }
            });
        }
    }

    /** 커밋 뒤. 못 지우면 새벽 작업이 다시 하고, 부른 사람에게는 503 {@code PHOTO_FILES_REMAIN} (바뀐 내용은 저장됐다) */
    private void deleteFilesNow(List<UUID> photoPublicIds) {
        PhotoStorage store = storage.getIfAvailable();
        boolean all = store != null;
        for (UUID photo : store == null ? List.<UUID>of() : photoPublicIds) {
            if (PhotoFileCleanupJob.deleteFiles(store, photo)) {
                // 끝난 트랜잭션의 연결이 아직 묶여 있어 새 트랜잭션으로 적는다
                newTransaction.executeWithoutResult(status -> jdbc
                        .sql("UPDATE photos SET files_deleted_at = :now WHERE public_id = :photo")
                        .param("now", Timestamp.from(clock.instant()))
                        .param("photo", photo)
                        .update());
            } else {
                all = false;
            }
        }
        if (!all) {
            throw new SceneException(ErrorCode.PHOTO_FILES_REMAIN);
        }
    }

    /** 동아리 글에서 빠진 사진을 뗀다. {@code post_photos}에 있는 것만. 행을 지우기 전에 부른다. 권한은 부르는 쪽이 봤다 */
    public void discardPostPhotos(long postId, Collection<Long> photoIds) {
        if (photoIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE id IN (SELECT photo_id FROM post_photos WHERE post_id = :post AND photo_id IN (:ids))
                          AND purpose = 'CLUB_POST' AND status = 'IN_USE'
                        """)
                .param("post", postId)
                .param("ids", photoIds)
                .update();
    }

    /** 사용 후 기록에서 빠진 사진을 뗀다. {@code reservation_return_photos}에 있는 것만. 행을 지우기 전에 부른다 */
    public void discardReturnPhotos(long reservationId, Collection<Long> photoIds) {
        if (photoIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE id IN (SELECT photo_id FROM reservation_return_photos
                                     WHERE reservation_id = :reservation AND photo_id IN (:ids))
                          AND purpose = 'CLUB_ITEM' AND status = 'IN_USE'
                        """)
                .param("reservation", reservationId)
                .param("ids", photoIds)
                .update();
    }

    /** 보관 기간이 지난 사용 후 기록들의 사진 전부. 행을 지우기 전에 부른다 */
    public void discardReturnPhotos(Collection<Long> reservationIds) {
        jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE id IN (SELECT photo_id FROM reservation_return_photos WHERE reservation_id IN (:ids))
                          AND purpose = 'CLUB_ITEM' AND status = 'IN_USE'
                        """)
                .param("ids", reservationIds)
                .update();
    }

    /** 이 회원의 프로필 사진 전부 (전체 · 동아리별). 탈퇴 완료 · 신고 처리 */
    public void discardProfilePhotos(long userId) {
        jdbc.sql("""
                        UPDATE photos SET status = 'DELETED'
                        WHERE owner_user_id = :user AND purpose IN ('USER_PROFILE', 'MEMBER_PROFILE') AND status = 'IN_USE'
                        """)
                .param("user", userId)
                .update();
    }

    /** 붙인 사진의 공개 ID (주소를 만들 때) */
    public UUID publicIdOf(long photoId) {
        return photos.findById(photoId).map(Photo::publicId).orElseThrow();
    }

    /**
     * 내가 올린 · 같은 용도 · 같은 동아리 · 붙이지 않은 · 24시간 안의 사진을 붙인다 (조건부 UPDATE 한 번이라
     * 같은 사진을 동시에 붙여도 하나만 된다). 아니면 400 PHOTO_NOT_USABLE. 사진의 내부 ID를 돌려준다.
     *
     * <p>붙이는 순간 공개 · 내부 경로로 복사된다. 부르는 쪽은 자기 검증을 모두 끝낸 뒤 마지막에 부른다
     * (복사 뒤 되돌려지면 복사한 파일이 정리 일괄 처리 때까지 남는다).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long use(UUID photoPublicId, long ownerUserId, PhotoPurpose purpose, @Nullable Long clubId) {
        Instant now = clock.instant();
        String clubCondition = clubId == null ? "club_id IS NULL" : "club_id = :club";
        JdbcClient.StatementSpec statement = jdbc.sql("""
                        UPDATE photos SET status = 'IN_USE', used_at = :now
                        WHERE public_id = :photo AND owner_user_id = :owner AND purpose = :purpose
                          AND status = 'TEMP' AND created_at > :cutoff AND %s
                        RETURNING id
                        """.formatted(clubCondition))
                .param("now", Timestamp.from(now))
                .param("photo", photoPublicId)
                .param("owner", ownerUserId)
                .param("purpose", purpose.name())
                .param("cutoff", Timestamp.from(now.minus(USE_WINDOW)));
        if (clubId != null) {
            statement = statement.param("club", clubId);
        }
        long id = statement.query(Long.class).optional()
                .orElseThrow(() -> new SceneException(ErrorCode.PHOTO_NOT_USABLE));

        PhotoStorage store = storage.getIfAvailable();
        if (store == null) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        for (PhotoKeys.Variant variant : PhotoKeys.Variant.values()) {
            store.copy(PhotoKeys.temp(photoPublicId, variant),
                    PhotoKeys.attached(purpose.visibility(), photoPublicId, variant));
        }
        return id;
    }

    private ImageProcessor.Processed processWithSlot(byte[] input, boolean card) {
        boolean acquired;
        try {
            acquired = processing.tryAcquire(PROCESSING_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        if (!acquired) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        try {
            return processor.process(input, card);
        } finally {
            processing.release();
        }
    }
}
