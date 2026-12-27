package com.chakchak.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThumbnailStorageTests {

    @TempDir
    Path root;

    private static byte[] image(String format, int width, int height, boolean transparent) throws IOException {
        BufferedImage image = new BufferedImage(width, height,
                transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        if (!transparent) {
            // 왼쪽 절반은 빨강, 오른쪽 절반은 파랑
            Graphics2D graphics = image.createGraphics();
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, width / 2, height);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(width / 2, 0, width - width / 2, height);
            graphics.dispose();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, format, bytes);
        return bytes.toByteArray();
    }

    /** JPEG 맨 앞에 Orientation만 담은 Exif를 넣는다. */
    private static byte[] withOrientation(byte[] jpeg, int orientation) {
        ByteBuffer exif = ByteBuffer.allocate(36);
        exif.putShort((short) 0xFFE1).putShort((short) 34).put("Exif\0\0".getBytes());
        exif.put("MM".getBytes()).putShort((short) 42).putInt(8);
        exif.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1)
                .putShort((short) orientation).putShort((short) 0).putInt(0);
        return ByteBuffer.allocate(jpeg.length + 36).put(jpeg, 0, 2).put(exif.array())
                .put(jpeg, 2, jpeg.length - 2).array();
    }

    private BufferedImage thumbnailOf(byte[] content, String extension) throws IOException {
        FileStorage storage = new FileStorage(root);
        return ImageIO.read(storage.thumbnail(storage.save(content, extension)).orElseThrow().getInputStream());
    }

    @Test
    void 짧은_변을_400으로_줄이고_작은_사진은_키우지_않는다() throws IOException {
        BufferedImage phone = thumbnailOf(image("png", 1179, 2556, false), "png");
        assertThat(phone.getWidth()).isEqualTo(400);
        assertThat(phone.getHeight()).isEqualTo(867);
        assertThat(thumbnailOf(image("png", 120, 80, false), "png").getWidth()).isEqualTo(120);
        assertThat(thumbnailOf(image("jpg", 6000, 4000, false), "jpg").getHeight()).isEqualTo(400);
        assertThat(thumbnailOf(image("png", 500, 9000, false), "png").getHeight()).isEqualTo(1600);
    }

    @Test
    void 사진_방향을_지킨다() throws IOException {
        byte[] wide = image("jpg", 800, 400, false);

        // 6: 시계 방향 90도. 왼쪽(빨강)이 위로 간다.
        BufferedImage right = thumbnailOf(withOrientation(wide, 6), "jpg");
        assertThat(right.getWidth()).isLessThan(right.getHeight());
        assertRed(right, right.getWidth() / 2, right.getHeight() / 4);
        assertBlue(right, right.getWidth() / 2, right.getHeight() * 3 / 4);
        // 8: 반시계 방향 90도
        BufferedImage left = thumbnailOf(withOrientation(wide, 8), "jpg");
        assertBlue(left, left.getWidth() / 2, left.getHeight() / 4);
        // 3: 180도
        BufferedImage upsideDown = thumbnailOf(withOrientation(wide, 3), "jpg");
        assertThat(upsideDown.getWidth()).isGreaterThan(upsideDown.getHeight());
        assertBlue(upsideDown, upsideDown.getWidth() / 4, upsideDown.getHeight() / 2);
    }

    @Test
    void 투명한_PNG는_흰_배경이_된다() throws IOException {
        Color color = new Color(thumbnailOf(image("png", 600, 900, true), "png").getRGB(50, 50));

        assertThat(List.of(color.getRed(), color.getGreen(), color.getBlue())).allMatch(value -> value > 250);
    }

    @Test
    void 만들_수_없으면_빈_값이고_파일을_남기지_않는다() throws IOException {
        FileStorage storage = new FileStorage(root);
        byte[] webp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', 'L', 1};
        byte[] broken = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3};

        assertThat(storage.thumbnail(storage.save(webp, "webp"))).isEmpty();
        assertThat(storage.thumbnail(storage.save(broken, "png"))).isEmpty();
        assertThat(storage.thumbnail("없는-파일.png")).isEmpty();
        assertThat(thumbnailFiles()).isEmpty();
    }

    @Test
    void 원본을_지우면_썸네일도_지운다() throws IOException {
        FileStorage storage = new FileStorage(root);
        String name = storage.save(image("png", 500, 500, false), "png");
        storage.thumbnail(name);
        assertThat(thumbnailFiles()).hasSize(1);

        storage.delete(name);

        assertThat(root.resolve(name)).doesNotExist();
        assertThat(thumbnailFiles()).isEmpty();
    }

    @Test
    void 만드는_사이에_원본이_삭제되면_썸네일을_남기지_않는다() throws IOException {
        FileStorage storage = new FileStorage(root);
        String name = storage.save(image("png", 500, 500, false), "png");
        storage.renderer = (source, target) -> {
            ThumbnailRenderer.render(source, target);
            storage.delete(name);
        };

        assertThat(storage.thumbnail(name)).isEmpty();
        assertThat(thumbnailFiles()).isEmpty();
    }

    @Test
    void 동시에_만드는_수를_제한한다() throws Exception {
        FileStorage storage = new FileStorage(root);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        CountDownLatch full = new CountDownLatch(FileStorage.THUMBNAIL_PERMITS);
        CountDownLatch release = new CountDownLatch(1);
        storage.renderer = (source, target) -> {
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            full.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            running.decrementAndGet();
            target.write(1);
        };
        List<Future<?>> requests = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                String name = storage.save(new byte[] {1}, "png");
                requests.add(pool.submit(() -> storage.thumbnail(name)));
            }
            assertThat(full.await(10, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(200);
            assertThat(running.get()).isEqualTo(FileStorage.THUMBNAIL_PERMITS);
            release.countDown();
            for (Future<?> request : requests) {
                request.get(10, TimeUnit.SECONDS);
            }
        }
        assertThat(most.get()).isEqualTo(FileStorage.THUMBNAIL_PERMITS);
        assertThat(thumbnailFiles()).hasSize(8);
    }

    private static void assertRed(BufferedImage image, int x, int y) {
        Color color = new Color(image.getRGB(x, y));
        assertThat(color.getRed()).isGreaterThan(200);
        assertThat(color.getBlue()).isLessThan(60);
    }

    private static void assertBlue(BufferedImage image, int x, int y) {
        Color color = new Color(image.getRGB(x, y));
        assertThat(color.getBlue()).isGreaterThan(200);
        assertThat(color.getRed()).isLessThan(60);
    }

    private List<Path> thumbnailFiles() throws IOException {
        Path thumbnails = root.resolve("thumbs");
        if (!Files.exists(thumbnails)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(thumbnails)) {
            return paths.toList();
        }
    }
}
