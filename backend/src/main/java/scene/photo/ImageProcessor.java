package scene.photo;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 올린 사진을 믿지 않고 새로 그린다. 결과는 메타데이터가 하나도 없는 jpg 두 벌이라
 * 위치(EXIF GPS) · XMP · 색 프로필 · 원본 썸네일이 남지 않는다.
 *
 * <p>JDK ImageIO만 쓴다. 디코딩 전에 헤더로 크기를 막고(압축 폭탄), 큰 사진은 줄여 읽어 메모리를 묶는다.
 */
@Component
public class ImageProcessor {

    /** 줄인 본 · 썸네일의 긴 변 */
    static final int DISPLAY_LONG_EDGE = 2048;
    static final int THUMB_LONG_EDGE = 400;
    /** 행사 카드는 화면 너비만큼 크다: 세로 포스터의 너비가 표시 크기(약 340)의 두 배를 넘게 */
    static final int CARD_LONG_EDGE = 1200;
    /** 헤더로 막는 상한. 앱이 2048px로 줄여 보내므로 넉넉하다 */
    static final int MAX_EDGE = 6000;
    static final long MAX_PIXELS = 24_000_000L;
    static final int MAX_RATIO = 20;
    static final float JPEG_QUALITY = 0.85f;
    static final float CARD_QUALITY = 0.92f;

    static {
        // 디코딩 중 임시 파일을 만들지 않는다 (원본이 디스크에 남지 않게)
        ImageIO.setUseCache(false);
    }

    public record Processed(byte[] display, byte[] thumb, int width, int height) {
    }

    public Processed process(byte[] input) {
        return process(input, false);
    }

    /** @param card 썸네일을 큰 카드에 쓴다 (행사 포스터) */
    public Processed process(byte[] input, boolean card) {
        Format format = Format.detect(input);
        BufferedImage decoded = decode(input, format);
        int orientation = format == Format.JPEG ? ExifOrientation.read(input) : 1;
        BufferedImage display = scale(orient(decoded, orientation), DISPLAY_LONG_EDGE);
        BufferedImage thumb = scale(display, card ? CARD_LONG_EDGE : THUMB_LONG_EDGE);
        return new Processed(encode(display, JPEG_QUALITY),
                encode(thumb, card ? CARD_QUALITY : JPEG_QUALITY), display.getWidth(), display.getHeight());
    }

    enum Format {
        JPEG("jpeg"),
        PNG("png");

        private final String readerName;

        Format(String readerName) {
            this.readerName = readerName;
        }

        /** 파일 이름 · Content-Type이 아니라 앞부분 바이트로 판단한다 */
        static Format detect(byte[] b) {
            if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
                return JPEG;
            }
            byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
            if (b.length >= png.length) {
                boolean same = true;
                for (int i = 0; i < png.length; i++) {
                    same &= b[i] == png[i];
                }
                if (same) {
                    return PNG;
                }
            }
            throw new SceneException(ErrorCode.PHOTO_FORMAT);
        }
    }

    private static BufferedImage decode(byte[] input, Format format) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.readerName);
        if (!readers.hasNext()) {
            throw new IllegalStateException("ImageIO reader 없음: " + format);
        }
        ImageReader reader = readers.next();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            // 메타데이터(텍스트 조각 압축 해제 등)는 읽지 않는다
            reader.setInput(in, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            checkSize(width, height);

            // 잘린 jpg는 예외 없이 회색으로 채워 돌려주므로 경고를 실패로 본다
            AtomicBoolean warned = new AtomicBoolean();
            reader.addIIOReadWarningListener((source, warning) -> warned.set(true));

            ImageReadParam param = reader.getDefaultReadParam();
            int step = Math.max(1, Math.max(width, height) / (DISPLAY_LONG_EDGE * 2));
            param.setSourceSubsampling(step, step, 0, 0);
            BufferedImage image = reader.read(0, param);
            if (warned.get() || image == null) {
                throw new SceneException(ErrorCode.PHOTO_FORMAT);
            }
            return image;
        } catch (IOException | RuntimeException e) {
            if (e instanceof SceneException scene) {
                throw scene;
            }
            // 깨진 파일 · CMYK jpg(JDK 미지원) · 지원하지 않는 png 형식
            throw new SceneException(ErrorCode.PHOTO_FORMAT);
        } finally {
            reader.dispose();
        }
    }

    static void checkSize(int width, int height) {
        int longEdge = Math.max(width, height);
        int shortEdge = Math.max(1, Math.min(width, height));
        if (width <= 0 || height <= 0 || longEdge > MAX_EDGE || (long) width * height > MAX_PIXELS
                || longEdge / shortEdge > MAX_RATIO) {
            throw new SceneException(ErrorCode.PHOTO_TOO_LARGE);
        }
    }

    /** EXIF 방향 값(1~8)대로 돌리거나 뒤집어 흰 바탕 sRGB 그림에 그린다 (png 투명 → 흰색) */
    static BufferedImage orient(BufferedImage src, int orientation) {
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5 && orientation <= 8;
        // AffineTransform(m00, m10, m01, m11, m02, m12): x' = m00·x + m01·y + m02, y' = m10·x + m11·y + m12
        AffineTransform t = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** 긴 변이 target 이하가 되게 줄인다. 한 번에 반 넘게 줄이지 않아 계단 현상을 줄인다 */
    static BufferedImage scale(BufferedImage src, int target) {
        BufferedImage current = src;
        while (Math.max(current.getWidth(), current.getHeight()) > target) {
            int longEdge = Math.max(current.getWidth(), current.getHeight());
            double ratio = Math.max(0.5, (double) target / longEdge);
            int w = Math.max(1, (int) Math.round(current.getWidth() * ratio));
            int h = Math.max(1, (int) Math.round(current.getHeight() * ratio));
            BufferedImage next = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = next.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(current, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            current = next;
        }
        return current;
    }

    /** 메타데이터 없이 새로 쓴다 (JFIF 머리만 들어간다) */
    static byte[] encode(BufferedImage image, float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new IllegalStateException("jpg 쓰기 실패", e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
