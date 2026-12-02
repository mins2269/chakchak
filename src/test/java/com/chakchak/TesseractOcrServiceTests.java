package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.chakchak.analysis.OcrException;
import com.chakchak.analysis.TesseractOcrService;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 실제 Tesseract로 읽는다. 설치되어 있지 않은 환경에서는 건너뛴다. 사진은 직접 그린 글자만 쓴다. */
class TesseractOcrServiceTests {

    private static final String EXECUTABLE = "/opt/homebrew/bin/tesseract";

    @TempDir
    Path directory;

    @Test
    void 영문과_숫자를_읽는다() throws IOException {
        assumeTrue(Files.isExecutable(Path.of(EXECUTABLE)), "Tesseract가 설치되어 있지 않습니다.");
        Path image = draw("COUPON 2026-12-31 LATTE", "SansSerif");

        String text = service().extract(image);

        assertThat(text.toUpperCase(Locale.ROOT)).contains("COUPON", "LATTE");
        assertThat(text).contains("2026");
    }

    @Test
    void 한글을_읽는다() throws IOException {
        assumeTrue(Files.isExecutable(Path.of(EXECUTABLE)), "Tesseract가 설치되어 있지 않습니다.");
        String font = Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
                .filter(name -> name.equals("Apple SD Gothic Neo") || name.equals("AppleGothic")
                        || name.contains("Nanum") || name.contains("Noto Sans CJK"))
                .findFirst().orElse(null);
        assumeTrue(font != null, "한글 글꼴이 없습니다.");
        Path image = draw("쿠폰 12월 31일까지 사용 가능", font);

        String text = service().extract(image).replaceAll("\\s+", "");

        // 짧은 한 줄은 Tesseract가 놓치는 경우가 있어 실제 스크린샷처럼 문장으로 시험한다.
        assertThat(text).contains("쿠폰", "12월", "31일");
    }

    @Test
    void 글자가_없는_이미지는_빈_결과다() throws IOException {
        assumeTrue(Files.isExecutable(Path.of(EXECUTABLE)), "Tesseract가 설치되어 있지 않습니다.");
        Path image = draw("", "SansSerif");

        assertThat(service().extract(image).strip()).isEmpty();
    }

    @Test
    void 없는_파일과_없는_실행_파일은_오류다() {
        assertThatThrownBy(() -> service().extract(directory.resolve("none.png")))
                .isInstanceOf(OcrException.class);
        assertThatThrownBy(() -> new TesseractOcrService("/no/such/tesseract", "eng", Duration.ofSeconds(5))
                .extract(writeBlank()))
                .isInstanceOf(OcrException.class);
    }

    private TesseractOcrService service() {
        return new TesseractOcrService(EXECUTABLE, "kor+eng", Duration.ofSeconds(60));
    }

    private Path writeBlank() {
        try {
            return draw("", "SansSerif");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path draw(String text, String fontName) throws IOException {
        BufferedImage image = new BufferedImage(1100, 220, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.setColor(Color.BLACK);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(fontName, Font.PLAIN, 72));
        g.drawString(text, 40, 130);
        g.dispose();
        Path file = directory.resolve("sample-" + System.nanoTime() + ".png");
        ImageIO.write(image, "png", file.toFile());
        return file;
    }
}
