package scene.photo;

/**
 * 사진 파일을 두는 곳. 운영은 S3, bootRun은 로컬 폴더, 테스트는 메모리.
 * 모든 동작은 같은 키로 다시 불러도 결과가 같다 (실패 뒤 다시 시도 · 정리 일괄 처리).
 */
public interface PhotoStorage {

    /** jpg 한 벌을 저장한다. 공개 경로면 오래 캐시해도 되는 파일로 둔다 (키를 덮어쓰지 않으므로) */
    void put(String key, byte[] jpeg);

    void copy(String fromKey, String toKey);

    /** 없는 키여도 실패하지 않는다 */
    void delete(String key);
}
