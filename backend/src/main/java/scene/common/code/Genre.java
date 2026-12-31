package scene.common.code;

/** 춤 장르. 크루 · 회원 · 행사가 같은 목록을 쓴다. 올장르만 행사 것이다 (DB CHECK와 같은 목록) */
public enum Genre {
    HIPHOP("힙합"),
    BREAKING("브레이킹"),
    LOCKING("락킹"),
    WAACKING("왁킹"),
    HOUSE("하우스"),
    POPPING("팝핑"),
    KRUMP("크럼프"),
    VOGUING("보깅"),
    CHOREOGRAPHY("코레오그래피"),
    GIRLS_HIPHOP("걸스힙합"),
    DANCEHALL("댄스홀"),
    SOUL("소울"),
    TUTTING("텃팅"),
    AFRO("아프로"),
    /** 올장르: 행사만 고른다. 어느 장르로 찾아도 함께 나온다. 동아리의 올장르는 저장하지 않고 구분으로 안다 */
    ALL("올장르");

    private final String label;

    Genre(String label) {
        this.label = label;
    }

    /** 화면 이름 (앱의 이름표와 같은 글자). 검색과 공유 페이지가 쓴다 */
    public String label() {
        return label;
    }
}
