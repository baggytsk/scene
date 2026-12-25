package scene.event;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 행사 시트 연결 (`scene.google.*`). 하나라도 비면 시트 기능만 503이고 서버는 뜬다.
 *
 * @param clientEmail 서비스 계정 메일
 * @param privateKey  서비스 계정 키 (PKCS#8에서 앞뒤 줄과 줄바꿈을 뺀 Base64 한 줄)
 * @param sheetId     행사 시트 파일 ID
 * @param posterFolderId 포스터 폴더 ID
 * @param baseUrl     구글 대신 부를 주소 (테스트용). 비면 구글
 */
@ConfigurationProperties("scene.google")
public record GoogleProperties(@Nullable String clientEmail, @Nullable String privateKey, @Nullable String sheetId,
        @Nullable String posterFolderId, @Nullable String baseUrl) {

    /** 비어 있는 설정의 환경 변수 이름 */
    List<String> missing() {
        List<String> names = new ArrayList<>();
        add(names, clientEmail, "SCENE_GOOGLE_CLIENT_EMAIL");
        add(names, privateKey, "SCENE_GOOGLE_PRIVATE_KEY");
        add(names, sheetId, "SCENE_EVENT_SHEET_ID");
        add(names, posterFolderId, "SCENE_EVENT_POSTER_FOLDER_ID");
        return names;
    }

    private static void add(List<String> names, @Nullable String value, String name) {
        if (value == null || value.isBlank()) {
            names.add(name);
        }
    }
}
