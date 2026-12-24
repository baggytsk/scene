package scene.photo;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import scene.user.WithdrawalCompleted;

/**
 * 탈퇴를 마치면 프로필 사진(전체 · 동아리별)을 지운 사진으로. 파일은 {@link PhotoFileCleanupJob}이 지운다.
 * 글 · 포스터 · 사용 후 기록 사진은 그 기능이 지우고, 동아리 대표 사진 · 동아리 행사 포스터는 동아리 것이라 남긴다.
 */
@Component
class PhotoWithdrawal {

    private final PhotoService photos;

    PhotoWithdrawal(PhotoService photos) {
        this.photos = photos;
    }

    @EventListener
    void completed(WithdrawalCompleted event) {
        photos.discardProfilePhotos(event.userId());
    }
}
