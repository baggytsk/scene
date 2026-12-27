package scene.user;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.PhotoUrls;
import scene.report.Suspensions;

/** 내 정보 보기 · 프로필 고치기 · 실명 입력 (FN-1) */
@Service
public class MeService {

    /** 닉네임은 마지막으로 바꾼 뒤 이만큼 지나야 다시 바꿀 수 있다 (가입 때 정한 닉네임은 세지 않는다) */
    public static final Duration NICKNAME_COOLDOWN = Duration.ofDays(30);

    private final UserRepository users;
    private final PhotoService photos;
    private final PhotoUrls photoUrls;
    private final Suspensions suspensions;
    private final UserPositions positions;
    private final Clock clock;

    MeService(UserRepository users, PhotoService photos, PhotoUrls photoUrls, Suspensions suspensions,
            UserPositions positions, Clock clock) {
        this.users = users;
        this.photos = photos;
        this.photoUrls = photoUrls;
        this.suspensions = suspensions;
        this.positions = positions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Me view(SceneAuthentication me) {
        return toMe(user(me.userId()), me);
    }

    /**
     * 프로필 세 칸을 통째로 바꾼다. 같은 값인 칸은 건드리지 않는다.
     * 사진은 다른 검증이 모두 끝난 뒤 마지막에 붙인다 (photos.md: 붙인 뒤 되돌려지는 경우를 커밋 실패로 좁힌다).
     */
    @Transactional
    public Me updateProfile(SceneAuthentication me, @Nullable String nickname, @Nullable String bio, @Nullable UUID photoId) {
        long userId = me.userId();
        User user = user(userId);
        Instant now = clock.instant();

        if (nickname != null && !nickname.equals(user.getNickname())) {
            Instant changeableAt = nicknameChangeableAt(user, now);
            if (changeableAt != null) {
                throw new SceneException(ErrorCode.NICKNAME_CHANGE_TOO_SOON);
            }
            if (users.existsByNicknameIgnoringCaseExcept(nickname, userId)) {
                throw new SceneException(ErrorCode.NICKNAME_TAKEN);
            }
            user.changeNickname(nickname, now);
        }
        user.changeBio(bio);

        Long current = user.getProfilePhotoId();
        UUID currentPublicId = current == null ? null : photos.publicIdOf(current);
        if (!Objects.equals(photoId, currentPublicId)) {
            Long next = photoId == null ? null : photos.use(photoId, userId, PhotoPurpose.USER_PROFILE, null);
            if (current != null) {
                photos.discard(current, userId);
            }
            user.changeProfilePhoto(next);
        }
        return toMe(user, me);
    }

    /** 비어 있으면 넣기, 있으면 한 번만 고치기. 같은 값이면 아무것도 하지 않는다 */
    @Transactional
    public Me enterRealName(SceneAuthentication me, String realName) {
        User user = user(me.userId());
        if (realName.equals(user.getRealName())) {
            return toMe(user, me);
        }
        if (user.getRealNameCorrectedAt() != null) {
            throw new SceneException(ErrorCode.REAL_NAME_LOCKED);
        }
        user.enterRealName(realName, clock.instant());
        return toMe(user, me);
    }

    /** 포지션을 통째로 바꾼다. 프로필과 나눈 까닭: 이 칸을 모르는 옛 앱이 닉네임만 고쳐도 지워지지 않게 */
    @Transactional
    public Me updatePosition(SceneAuthentication me, UserPositions.Position position) {
        positions.save(me.userId(), position);
        return toMe(user(me.userId()), me);
    }

    /** 알림 설정을 통째로 바꾼다 (지금 칸은 푸시 켜기 · 끄기 하나) */
    @Transactional
    public Me updateSettings(SceneAuthentication me, boolean pushEnabled) {
        User user = user(me.userId());
        user.changePushEnabled(pushEnabled);
        return toMe(user, me);
    }

    private User user(long userId) {
        // 회원 상태 필터가 이 요청에서 이미 읽은 회원이다
        return users.findById(userId).orElseThrow(() -> new SceneException(ErrorCode.UNAUTHORIZED));
    }

    private static @Nullable Instant nicknameChangeableAt(User user, Instant now) {
        if (user.getNicknameChangedAt() == null) {
            return null;
        }
        Instant at = user.getNicknameChangedAt().plus(NICKNAME_COOLDOWN);
        return now.isBefore(at) ? at : null;
    }

    private Me toMe(User user, SceneAuthentication me) {
        ProfilePhoto photo = null;
        if (user.getProfilePhotoId() != null) {
            UUID publicId = photos.publicIdOf(user.getProfilePhotoId());
            photo = new ProfilePhoto(publicId, photoUrls.published(publicId, PhotoKeys.Variant.DISPLAY),
                    photoUrls.published(publicId, PhotoKeys.Variant.THUMB));
        }
        return new Me(user.getPublicId(), user.getStatus(), user.getNickname(), user.getBio(), user.getRealName(),
                user.getRealName() == null || user.getRealNameCorrectedAt() == null, photo,
                nicknameChangeableAt(user, clock.instant()), user.isPushEnabled(), me.serviceAdmin(), user.getCreatedAt(),
                user.getStatus() == UserStatus.SUSPENDED ? suspensions.current(user.getId()).orElse(null) : null,
                positions.of(user.getId()),
                user.getStatus() == UserStatus.WITHDRAWAL_PENDING && user.getWithdrawalRequestedAt() != null
                        ? WithdrawalPeriod.completesAt(user.getWithdrawalRequestedAt()) : null);
    }

    /**
     * 내 정보. 실명은 본인에게만 이렇게 나간다.
     *
     * @param serviceAdmin 앱이 검수 메뉴를 보일지만 정한다. 판정은 요청마다 서버가 다시 한다
     * @param suspension   정지된 회원만: 사유와 기간
     * @param withdrawalCompletesAt 탈퇴 대기 회원만: 정보가 지워지는 때
     */
    public record Me(UUID publicId, UserStatus status, String nickname, @Nullable String bio,
            @Nullable String realName, boolean realNameEditable, @Nullable ProfilePhoto profilePhoto,
            @Nullable Instant nicknameChangeableAt, boolean pushEnabled, boolean serviceAdmin,
            Instant createdAt, Suspensions.@Nullable Suspension suspension,
            UserPositions.Position position, @Nullable Instant withdrawalCompletesAt) {
    }

    public record ProfilePhoto(UUID photoId, String url, String thumbUrl) {
    }
}
