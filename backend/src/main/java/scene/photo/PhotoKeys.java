package scene.photo;

import java.util.UUID;

/**
 * 저장소 키. 경로 앞부분이 접근 규칙이다: {@code temp/}는 어디에서도 내보내지 않고, {@code public/}은 CDN이 누구에게나,
 * {@code internal/}은 서명 주소로만 내보낸다.
 * 키는 덮어쓰지 않는다 (새 사진 = 새 공개 ID).
 */
public final class PhotoKeys {

    private PhotoKeys() {
    }

    /** 줄인 본(긴 변 2048px) · 썸네일(400px) */
    public enum Variant {
        DISPLAY("display"),
        THUMB("thumb");

        private final String fileName;

        Variant(String fileName) {
            this.fileName = fileName;
        }
    }

    /** 올린 직후 (비공개) */
    public static String temp(UUID photoPublicId, Variant variant) {
        return "temp/photos/" + photoPublicId + "/" + variant.fileName + ".jpg";
    }

    /** 공개 사진을 붙인 뒤 */
    public static String published(UUID photoPublicId, Variant variant) {
        return "public/photos/" + photoPublicId + "/" + variant.fileName + ".jpg";
    }

    /** 동아리 내부 사진을 붙인 뒤 (서명 주소로만 열린다) */
    public static String internal(UUID photoPublicId, Variant variant) {
        return "internal/photos/" + photoPublicId + "/" + variant.fileName + ".jpg";
    }

    /** 붙일 때 복사할 자리 */
    static String attached(PhotoVisibility visibility, UUID photoPublicId, Variant variant) {
        return visibility == PhotoVisibility.PUBLIC ? published(photoPublicId, variant)
                : internal(photoPublicId, variant);
    }
}
