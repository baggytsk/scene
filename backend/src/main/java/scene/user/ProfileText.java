package scene.user;

import java.text.Normalizer;
import org.jspecify.annotations.Nullable;

/**
 * 사람이 입력한 프로필 글자(닉네임 · 실명 · 소개)를 검사 전에 정규화한다.
 * NFC로 바꾸고(DB CHECK는 NFC만 받는다) 앞뒤 공백을 지우며, 빈 문자열은 없음으로 본다.
 * 요청 record의 생성자에서 불러 {@code @Valid}가 정규화된 값을 보게 한다.
 */
public final class ProfileText {

    private ProfileText() {
    }

    public static @Nullable String clean(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFC).strip();
        return normalized.isEmpty() ? null : normalized;
    }
}
