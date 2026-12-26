package scene.club;

import java.util.List;
import java.util.UUID;

/** 가입 질문. 고르기면 보기 2~10개, 단답이면 보기 없음. 글 · 종류 · 보기가 바뀌면 새 질문이라 번호도 새로 받는다 */
public record JoinQuestion(UUID questionId, String label, Kind kind, List<String> options, boolean required) {

    public enum Kind {
        SHORT, CHOICE
    }

    /** 신청할 때의 질문 글과 답. 질문을 나중에 고쳐도 그대로 남는다 */
    public record Answer(String label, String answer) {
    }

    boolean sameContent(String label, Kind kind, List<String> options) {
        return this.label.equals(label) && this.kind == kind && this.options.equals(options);
    }
}
