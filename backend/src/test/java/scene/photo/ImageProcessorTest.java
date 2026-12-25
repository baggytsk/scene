package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

class ImageProcessorTest {

    final ImageProcessor processor = new ImageProcessor();

    @Test
    void 결과_jpg에는_JFIF_머리_말고_메타데이터_세그먼트가_없다() {
        byte[] input = TestImages.insertSegments(TestImages.jpeg(40, 20), TestImages.exif(6, false));
        input = TestImages.insertSegments(input, TestImages.otherMetadata());

        ImageProcessor.Processed result = processor.process(input);

        for (byte[] output : List.of(result.display(), result.thumb())) {
            List<Integer> markers = TestImages.markersBeforeScan(output);
            assertThat(markers.getFirst()).isEqualTo(0xE0);
            assertThat(markers).noneMatch(m -> (m >= 0xE1 && m <= 0xEF) || m == 0xFE);
            assertThat(new String(output, StandardCharsets.ISO_8859_1)).doesNotContain("GPS", "Exif", "xmpmeta");
        }
    }

    @Test
    void png의_글_조각도_남지_않고_투명한_곳은_흰색이다() {
        ImageProcessor.Processed result = processor.process(TestImages.transparentPngWithText());

        assertThat(new String(result.display(), StandardCharsets.ISO_8859_1)).doesNotContain("secret");
        Color pixel = new Color(TestImages.read(result.display()).getRGB(20, 10));
        assertThat(pixel.getRed()).isGreaterThan(240);
        assertThat(pixel.getGreen()).isGreaterThan(240);
        assertThat(pixel.getBlue()).isGreaterThan(240);
    }

    /** 40×20, 빨간 칸은 저장된 그림의 왼쪽 위. 방향 값대로 바로 세운 뒤 빨간 칸이 있어야 할 곳 */
    @ParameterizedTest
    @CsvSource({
            "1, 40, 20, 5, 5",
            "2, 40, 20, 34, 5",
            "3, 40, 20, 34, 14",
            "4, 40, 20, 5, 14",
            "5, 20, 40, 5, 5",
            "6, 20, 40, 14, 5",
            "7, 20, 40, 14, 34",
            "8, 20, 40, 5, 34"})
    void EXIF_방향대로_돌려_저장한다(int orientation, int width, int height, int redX, int redY) {
        for (boolean little : new boolean[] {true, false}) {
            byte[] input = TestImages.insertSegments(TestImages.jpeg(40, 20), TestImages.exif(orientation, little));

            ImageProcessor.Processed result = processor.process(input);

            BufferedImage out = TestImages.read(result.display());
            assertThat(out.getWidth()).isEqualTo(width);
            assertThat(out.getHeight()).isEqualTo(height);
            assertThat(TestImages.isRed(out, redX, redY)).as("orientation %d little %s", orientation, little).isTrue();
        }
    }

    @Test
    void 깨진_EXIF는_돌리지_않는다() {
        byte[] exif = TestImages.exif(6, false);
        // IFD 위치를 파일 밖으로
        exif[4 + 6 + 4] = 0x7F;
        byte[] input = TestImages.insertSegments(TestImages.jpeg(40, 20), exif);

        BufferedImage out = TestImages.read(processor.process(input).display());

        assertThat(out.getWidth()).isEqualTo(40);
        assertThat(TestImages.isRed(out, 5, 5)).isTrue();
    }

    @Test
    void 줄인_본은_긴_변_2048_썸네일은_400이다() {
        ImageProcessor.Processed result = processor.process(TestImages.jpeg(5000, 2500));

        assertThat(result.width()).isEqualTo(2048);
        assertThat(result.height()).isEqualTo(1024);
        BufferedImage thumb = TestImages.read(result.thumb());
        assertThat(thumb.getWidth()).isEqualTo(400);
        assertThat(thumb.getHeight()).isEqualTo(200);
    }

    @Test
    void 행사_포스터의_썸네일은_카드_너비의_두_배가_넘는다() {
        BufferedImage thumb = TestImages.read(processor.process(TestImages.jpeg(1600, 2000), true).thumb());
        assertThat(thumb.getWidth()).isEqualTo(960);
        assertThat(thumb.getHeight()).isEqualTo(1200);
    }

    @Test
    void 작은_사진은_키우지_않는다() {
        ImageProcessor.Processed result = processor.process(TestImages.jpeg(300, 200));

        assertThat(result.width()).isEqualTo(300);
        assertThat(TestImages.read(result.thumb()).getWidth()).isEqualTo(300);
    }

    @Test
    void png도_jpg로_바꾼다() {
        ImageProcessor.Processed result = processor.process(TestImages.png(TestImages.marked(40, 20)));

        assertThat(result.display()[0] & 0xFF).isEqualTo(0xFF);
        assertThat(result.display()[1] & 0xFF).isEqualTo(0xD8);
    }

    @Test
    void jpg_png가_아니면_거부한다() {
        byte[] gif = "GIF89a....".getBytes(StandardCharsets.US_ASCII);
        byte[] text = "hello".getBytes(StandardCharsets.US_ASCII);

        assertCode(gif, ErrorCode.PHOTO_FORMAT);
        assertCode(text, ErrorCode.PHOTO_FORMAT);
        assertCode(new byte[0], ErrorCode.PHOTO_FORMAT);
    }

    @Test
    void 잘린_파일은_거부한다() {
        byte[] jpeg = TestImages.jpeg(400, 300);
        assertCode(Arrays.copyOf(jpeg, jpeg.length / 2), ErrorCode.PHOTO_FORMAT);
        byte[] png = TestImages.png(TestImages.marked(400, 300));
        assertCode(Arrays.copyOf(png, png.length / 2), ErrorCode.PHOTO_FORMAT);
    }

    @Test
    void 큰_픽셀은_디코딩_전에_헤더로_거부한다() {
        // 본문 없이 헤더만: 디코딩했다면 PHOTO_FORMAT이 났을 것
        assertCode(TestImages.pngHeaderOnly(6001, 100), ErrorCode.PHOTO_TOO_LARGE);
        assertCode(TestImages.pngHeaderOnly(5000, 5000), ErrorCode.PHOTO_TOO_LARGE);
        assertCode(TestImages.pngHeaderOnly(100_000, 100_000), ErrorCode.PHOTO_TOO_LARGE);
    }

    @Test
    void 너무_긴_비율은_거부한다() {
        assertCode(TestImages.png(TestImages.marked(420, 20)), ErrorCode.PHOTO_TOO_LARGE);
        assertThat(processor.process(TestImages.png(TestImages.marked(400, 20))).width()).isEqualTo(400);
    }

    private void assertCode(byte[] input, ErrorCode code) {
        assertThatThrownBy(() -> processor.process(input))
                .isInstanceOfSatisfying(SceneException.class, e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
