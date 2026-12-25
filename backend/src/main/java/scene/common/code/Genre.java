package scene.common.code;

/** 춤 장르. 동아리와 행사가 같은 목록을 쓴다. 올장르만 행사 것이다 (DB CHECK와 같은 목록) */
public enum Genre {
    HIPHOP,
    BREAKING,
    LOCKING,
    WAACKING,
    HOUSE,
    POPPING,
    KRUMP,
    VOGUING,
    CHOREOGRAPHY,
    GIRLS_HIPHOP,
    DANCEHALL,
    SOUL,
    TUTTING,
    AFRO,
    /** 올장르: 행사만 고른다. 어느 장르로 찾아도 함께 나온다 */
    ALL
}
