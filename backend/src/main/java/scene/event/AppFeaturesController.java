package scene.event;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.auth.google.GoogleClient;

/** 앱과 웹이 켤 때 한 번 읽는 켜고 끄는 기능. 못 읽으면 꺼짐으로 본다 */
@RestController
class AppFeaturesController {

    private final AppFeatures features;

    AppFeaturesController(EventCreation creation, GoogleClient google) {
        this.features = new AppFeatures(creation.on(), google.configured());
    }

    /** 공개 (로그인 전에도) */
    @GetMapping("/app/features")
    ResponseEntity<AppFeatures> features() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(features);
    }

    /**
     * @param eventCreation 회원이 행사를 새로 올릴 수 있는가
     * @param googleLogin 구글 로그인 버튼을 보일까
     */
    record AppFeatures(boolean eventCreation, boolean googleLogin) {
    }
}
