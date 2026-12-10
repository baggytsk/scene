package scene.photo;

/**
 * jpg의 EXIF(APP1)에서 방향 태그(0x0112) 하나만 읽는다. 라이브러리 없이 짧게 짰으므로
 * 모든 위치를 범위 검사하고, 무엇이든 이상하면 1(돌리지 않음)로 본다.
 */
final class ExifOrientation {

    private static final int TAG_ORIENTATION = 0x0112;
    private static final int TYPE_SHORT = 3;
    private static final int MAX_ENTRIES = 512;

    private ExifOrientation() {
    }

    static int read(byte[] b) {
        try {
            return find(b);
        } catch (RuntimeException e) {
            return 1;
        }
    }

    private static int find(byte[] b) {
        int i = 2; // SOI 뒤
        while (i + 4 <= b.length) {
            if ((b[i] & 0xFF) != 0xFF) {
                return 1;
            }
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xFF) { // 채움 바이트
                i++;
                continue;
            }
            if (marker == 0xDA || marker == 0xD9) { // 영상 데이터 시작 · 끝: 그 뒤엔 EXIF가 없다
                return 1;
            }
            int length = u16(b, i + 2, false);
            int start = i + 4;
            int end = i + 2 + length;
            if (length < 2 || end > b.length) {
                return 1;
            }
            if (marker == 0xE1 && end - start >= 6 && b[start] == 'E' && b[start + 1] == 'x' && b[start + 2] == 'i'
                    && b[start + 3] == 'f' && b[start + 4] == 0 && b[start + 5] == 0) {
                return fromTiff(b, start + 6, end);
            }
            i = end;
        }
        return 1;
    }

    private static int fromTiff(byte[] b, int tiff, int end) {
        if (tiff + 8 > end) {
            return 1;
        }
        boolean little;
        if (b[tiff] == 'I' && b[tiff + 1] == 'I') {
            little = true;
        } else if (b[tiff] == 'M' && b[tiff + 1] == 'M') {
            little = false;
        } else {
            return 1;
        }
        if (u16(b, tiff + 2, little) != 42) {
            return 1;
        }
        long ifdOffset = u32(b, tiff + 4, little);
        if (ifdOffset < 8 || tiff + ifdOffset + 2 > end) {
            return 1;
        }
        int ifd = (int) (tiff + ifdOffset);
        int count = u16(b, ifd, little);
        if (count > MAX_ENTRIES || ifd + 2 + (long) count * 12 > end) {
            return 1;
        }
        for (int n = 0; n < count; n++) {
            int entry = ifd + 2 + n * 12;
            if (u16(b, entry, little) == TAG_ORIENTATION) {
                if (u16(b, entry + 2, little) != TYPE_SHORT) {
                    return 1;
                }
                int value = u16(b, entry + 8, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static int u16(byte[] b, int at, boolean little) {
        int a = b[at] & 0xFF;
        int c = b[at + 1] & 0xFF;
        return little ? (c << 8) | a : (a << 8) | c;
    }

    private static long u32(byte[] b, int at, boolean little) {
        long v = 0;
        for (int k = 0; k < 4; k++) {
            int shift = little ? 8 * k : 8 * (3 - k);
            v |= (long) (b[at + k] & 0xFF) << shift;
        }
        return v;
    }
}
