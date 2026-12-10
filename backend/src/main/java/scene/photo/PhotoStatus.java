package scene.photo;

/** 올린 직후 TEMP(비공개), 글 · 프로필에 붙으면 IN_USE, 바뀌거나 지워지면 DELETED (파일은 일괄 처리가 지운다) */
public enum PhotoStatus {
    TEMP,
    IN_USE,
    DELETED
}
