package scene.photo;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

/** 처리 테스트용 사진을 코드로 만든다 (실제 위치가 든 사진을 레포에 두지 않는다) */
public final class TestImages {

    static final Color RED = new Color(220, 20, 20);

    private TestImages() {
    }

    /** 흰 바탕에 왼쪽 위 10×10 빨간 칸 */
    static BufferedImage marked(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setColor(RED);
        g.fillRect(0, 0, 10, 10);
        g.dispose();
        return image;
    }

    static byte[] jpeg(BufferedImage image) {
        return write(image, "jpeg");
    }

    static byte[] png(BufferedImage image) {
        return write(image, "png");
    }

    public static byte[] jpeg(int width, int height) {
        return jpeg(marked(width, height));
    }

    /** jpg의 SOI 바로 뒤에 세그먼트를 끼운다 */
    static byte[] insertSegments(byte[] jpeg, byte[]... segments) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        for (byte[] segment : segments) {
            out.writeBytes(segment);
        }
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    static byte[] segment(int marker, byte[] payload) {
        ByteBuffer buffer = ByteBuffer.allocate(4 + payload.length);
        buffer.put((byte) 0xFF).put((byte) marker).putShort((short) (payload.length + 2)).put(payload);
        return buffer.array();
    }

    /** EXIF APP1: 방향 태그 + 가짜 좌표 글자 (큰 · 작은 엔디안 선택) */
    static byte[] exif(int orientation, boolean little) {
        byte[] text = "GPS 37.5665N 126.9780E\0".getBytes(StandardCharsets.US_ASCII);
        int entries = 2;
        int ifdSize = 2 + entries * 12 + 4;
        ByteBuffer tiff = ByteBuffer.allocate(8 + ifdSize + text.length);
        tiff.order(little ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
        tiff.put(little ? (byte) 'I' : (byte) 'M').put(little ? (byte) 'I' : (byte) 'M');
        tiff.putShort((short) 42).putInt(8);
        tiff.putShort((short) entries);
        // ImageDescription (ASCII)
        tiff.putShort((short) 0x010E).putShort((short) 2).putInt(text.length).putInt(8 + ifdSize);
        // Orientation (SHORT)
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        tiff.putInt(0);
        tiff.put(text);
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes(tiff.array());
        return segment(0xE1, payload.toByteArray());
    }

    /** XMP · IPTC(APP13) · 주석 */
    static byte[][] otherMetadata() {
        return new byte[][] {
                segment(0xE1, "http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>gps</x:xmpmeta>".getBytes(StandardCharsets.UTF_8)),
                segment(0xED, "Photoshop 3.0\0iptc".getBytes(StandardCharsets.US_ASCII)),
                segment(0xFE, "comment".getBytes(StandardCharsets.US_ASCII))};
    }

    /** 반투명 png에 tEXt 조각 */
    static byte[] transparentPngWithText() {
        BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        byte[] png = png(image);
        byte[] text = chunk("tEXt", "Comment\0secret place".getBytes(StandardCharsets.ISO_8859_1));
        int afterHeader = 8 + 25; // 서명 + IHDR
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(png, 0, afterHeader);
        out.writeBytes(text);
        out.write(png, afterHeader, png.length - afterHeader);
        return out.toByteArray();
    }

    /** 헤더만 있는 png (가로 · 세로만 크다) */
    static byte[] pngHeaderOnly(int width, int height) {
        ByteBuffer ihdr = ByteBuffer.allocate(13).putInt(width).putInt(height)
                .put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        out.writeBytes(chunk("IHDR", ihdr.array()));
        return out.toByteArray();
    }

    /** 영상 데이터 시작(SOS) 전까지의 마커 */
    static List<Integer> markersBeforeScan(byte[] jpeg) {
        List<Integer> markers = new ArrayList<>();
        int i = 2;
        while (i + 4 <= jpeg.length) {
            int marker = jpeg[i + 1] & 0xFF;
            markers.add(marker);
            if (marker == 0xDA) {
                break;
            }
            int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
            i += 2 + length;
        }
        return markers;
    }

    static BufferedImage read(byte[] bytes) {
        try {
            return ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean isRed(BufferedImage image, int x, int y) {
        Color c = new Color(image.getRGB(x, y));
        return c.getRed() > 150 && c.getGreen() < 100 && c.getBlue() < 100;
    }

    private static byte[] chunk(String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(typeBytes).put(data)
                .putInt((int) crc.getValue()).array();
    }

    private static byte[] write(BufferedImage image, String format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, format, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
