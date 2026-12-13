package scene.board;

/** 글 종류. 만든 뒤 바뀌지 않는다 */
public enum PostKind {
    /** 일반 글 (글쓰기 권한) */
    POST,
    /** 공지 (공지 작성 권한). 고정 · 일정 칸을 달 수 있고, 올리면 부원에게 알린다 */
    NOTICE
}
