package scene.photo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** bootRun(local 프로필) 전용: 사진을 로컬 폴더에 둔다. 공개 경로만 {@link LocalPhotoConfig}가 내보낸다 */
@Component
@Profile("local")
class LocalPhotoStorage implements PhotoStorage {

    private final Path root;

    LocalPhotoStorage(PhotoProperties properties) {
        if (properties.localDir() == null || properties.localDir().isBlank()) {
            throw new IllegalStateException("scene.photos.local-dir가 없다");
        }
        this.root = Path.of(properties.localDir()).toAbsolutePath().normalize();
    }

    Path root() {
        return root;
    }

    @Override
    public void put(String key, byte[] jpeg) {
        try {
            Path file = resolve(key);
            Files.createDirectories(file.getParent());
            Files.write(file, jpeg);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void copy(String fromKey, String toKey) {
        try {
            Path to = resolve(toKey);
            Files.createDirectories(to.getParent());
            Files.copy(resolve(fromKey), to, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path resolve(String key) {
        Path file = root.resolve(key).normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("폴더 밖 키: " + key);
        }
        return file;
    }
}
