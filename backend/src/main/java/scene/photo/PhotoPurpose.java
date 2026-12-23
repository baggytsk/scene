package scene.photo;

/**
 * 사진을 올리는 이유. 용도가 공개 여부와 동아리 필요 여부를 정하고, 올린 뒤 바뀌지 않는다.
 * 붙일 때는 같은 용도로만 붙는다 ({@link PhotoService#use}).
 */
public enum PhotoPurpose {
    /** 전역 프로필 사진 */
    USER_PROFILE(PhotoVisibility.PUBLIC),
    /** 동아리 대표 사진. 만들기 전에는 동아리가 없어 동아리 없이 올린다 */
    CLUB_COVER(PhotoVisibility.PUBLIC),
    /** 행사 포스터 · 사후 기록 */
    EVENT(PhotoVisibility.PUBLIC),
    /** 동아리별 프로필 사진 */
    MEMBER_PROFILE(PhotoVisibility.CLUB),
    /** 동아리 게시판 */
    CLUB_POST(PhotoVisibility.CLUB),
    /** 물품 · 연습 공간 사용 후 기록. 사용 후 기록은 담당자 · 예약 승인 권한자에게만 주소를 준다 */
    CLUB_ITEM(PhotoVisibility.CLUB);

    private final PhotoVisibility visibility;

    PhotoPurpose(PhotoVisibility visibility) {
        this.visibility = visibility;
    }

    public PhotoVisibility visibility() {
        return visibility;
    }
}
