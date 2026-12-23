package scene.photo;

import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;

/**
 * 사진 올리기. 한 요청에 한 장 (글 하나에 여러 장이면 장마다 올리고 실패한 장만 다시).
 * 동아리 내부 용도는 {@code clubId}가 필요하고 그 동아리의 활동 부원만, 공개 용도는 {@code clubId}를 받지 않는다.
 * 응답에는 주소가 없다: 붙이기 전 사진은 어디에서도 열리지 않고, 앱은 고른 사진을 그대로 보여 준다.
 */
@RestController
class PhotoController {

    private final PhotoService photos;

    PhotoController(PhotoService photos) {
        this.photos = photos;
    }

    @PostMapping(path = "/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    UploadResponse upload(SceneAuthentication user, @RequestParam PhotoPurpose purpose,
            @RequestParam(required = false) @Nullable UUID clubId, @RequestPart MultipartFile file)
            throws IOException {
        if ((purpose.visibility() == PhotoVisibility.CLUB) != (clubId != null)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        return new UploadResponse(clubId == null ? photos.upload(user.userId(), purpose, file.getBytes())
                : photos.uploadToClub(clubId, user.userId(), purpose, file.getBytes()));
    }

    record UploadResponse(UUID photoId) {
    }
}
