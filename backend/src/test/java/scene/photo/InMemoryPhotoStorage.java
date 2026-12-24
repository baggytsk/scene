package scene.photo;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestComponent;

/** 테스트 저장소. {@link #failPutNumber}로 n번째 put을 실패시킨다 */
@TestComponent
public class InMemoryPhotoStorage implements PhotoStorage {

    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final AtomicInteger puts = new AtomicInteger();
    private volatile int failPutNumber = -1;
    private volatile String failDeleteKey;

    @Override
    public void put(String key, byte[] jpeg) {
        if (puts.incrementAndGet() == failPutNumber) {
            throw new IllegalStateException("저장 실패 (테스트)");
        }
        files.put(key, jpeg);
    }

    @Override
    public void copy(String fromKey, String toKey) {
        byte[] from = files.get(fromKey);
        if (from == null) {
            throw new IllegalStateException("없는 키 " + fromKey);
        }
        files.put(toKey, from);
    }

    @Override
    public void delete(String key) {
        if (key.equals(failDeleteKey)) {
            throw new IllegalStateException("지우기 실패 (테스트)");
        }
        files.remove(key);
    }

    public Set<String> keys() {
        return new TreeSet<>(files.keySet());
    }

    byte[] get(String key) {
        return files.get(key);
    }

    /** 이 키만 못 지우게. null이면 풀기 */
    public void failDelete(String key) {
        failDeleteKey = key;
    }

    void failPut(int number) {
        failPutNumber = number;
    }

    public void reset() {
        files.clear();
        puts.set(0);
        failPutNumber = -1;
        failDeleteKey = null;
    }
}
