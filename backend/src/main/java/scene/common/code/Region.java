package scene.common.code;

/** 지역: 시 · 도 17개 (DB CHECK와 같은 목록). 행정구역 이름이 바뀌어도 코드는 그대로 둔다 */
public enum Region {
    SEOUL("서울"),
    BUSAN("부산"),
    DAEGU("대구"),
    INCHEON("인천"),
    GWANGJU("광주"),
    DAEJEON("대전"),
    ULSAN("울산"),
    SEJONG("세종"),
    GYEONGGI("경기"),
    GANGWON("강원"),
    CHUNGBUK("충북"),
    CHUNGNAM("충남"),
    JEONBUK("전북"),
    JEONNAM("전남"),
    GYEONGBUK("경북"),
    GYEONGNAM("경남"),
    JEJU("제주");

    private final String label;

    Region(String label) {
        this.label = label;
    }

    /** 화면 이름 (앱의 이름표와 같은 글자). 검색과 공유 페이지가 쓴다 */
    public String label() {
        return label;
    }
}
