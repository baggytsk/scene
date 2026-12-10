package scene.photo;

import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import scene.common.security.SceneAuthentication;

/**
 * 사진 올리기. 한 요청에 한 장 (글 하나에 여러 장이면 장마다 올리고 실패한 장만 다시).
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
            @RequestPart MultipartFile file) throws IOException {
        return new UploadResponse(photos.upload(user.userId(), purpose, file.getBytes()));
    }

    record UploadResponse(UUID photoId) {
    }
}
