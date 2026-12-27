package com.chakchak.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/** 목록과 홈에 쓸 작은 JPEG를 만든다. EXIF 방향을 적용하고, 투명한 부분은 흰색이 된다. */
final class ThumbnailRenderer {

    /** 짧은 변을 이 길이로 줄인다. */
    static final int SHORT_SIDE = 400;
    /** 아주 긴 사진이 커지지 않게 긴 변도 제한한다. */
    static final int LONG_SIDE = 1600;
    /** 한 번에 메모리에 푸는 화소 수. 넘으면 건너뛰며 읽는다. (약 32MB) */
    private static final long MAX_DECODED_PIXELS = 8_000_000L;
    private static final long MAX_SOURCE_PIXELS = 100_000_000L;
    private static final float QUALITY = 0.8f;
    /** EXIF와 PNG의 eXIf를 찾을 때 읽는 파일 앞부분 */
    private static final int HEADER_BYTES = 256 * 1024;

    private ThumbnailRenderer() {
    }

    /** @throws IOException 읽을 수 없는 형식(WEBP 등)이거나 너무 큰 사진 */
    static void render(Path source, OutputStream target) throws IOException {
        int orientation = orientation(source);
        BufferedImage image = read(source);
        write(draw(image, orientation), target);
    }

    private static BufferedImage read(Path source) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(source.toFile())) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("읽을 수 없는 이미지 형식입니다.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                long pixels = (long) width * height;
                if (pixels > MAX_SOURCE_PIXELS) {
                    throw new IOException("사진이 너무 큽니다.");
                }
                // 글자가 깨지지 않게 목표의 두 배까지만 건너뛰고, 메모리 한도를 넘으면 더 건너뛴다.
                int step = Math.max(1, Math.min(width, height) / (SHORT_SIDE * 2));
                while (pixels / ((long) step * step) > MAX_DECODED_PIXELS) {
                    step++;
                }
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage draw(BufferedImage image, int orientation) {
        double scale = Math.min(1.0, Math.min(
                (double) SHORT_SIDE / Math.min(image.getWidth(), image.getHeight()),
                (double) LONG_SIDE / Math.max(image.getWidth(), image.getHeight())));
        // 한 번에 크게 줄이면 글자가 깨지므로 절반씩 줄인다.
        BufferedImage current = image;
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height) {
            current = resize(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return rotate(resize(current, width, height), orientation);
    }

    private static BufferedImage resize(BufferedImage image, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, width, height);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(image, 0, 0, width, height, null);
        graphics.dispose();
        return result;
    }

    /** EXIF Orientation 1~8을 화면에 보이는 방향으로 바꾼다. */
    private static BufferedImage rotate(BufferedImage image, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return image;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            default -> new AffineTransform(0, -1, 1, 0, 0, width);
        };
        boolean sideways = orientation >= 5;
        BufferedImage result = new BufferedImage(
                sideways ? height : width, sideways ? width : height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        graphics.drawImage(image, transform, null);
        graphics.dispose();
        return result;
    }

    private static void write(BufferedImage image, OutputStream target) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(target)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITY);
            writer.setOutput(output);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    /** JPEG의 APP1(Exif) 또는 PNG의 eXIf에서 방향을 읽는다. 없거나 깨졌으면 1(그대로). */
    private static int orientation(Path source) throws IOException {
        byte[] head;
        try (var input = Files.newInputStream(source)) {
            head = input.readNBytes(HEADER_BYTES);
        }
        try {
            ByteBuffer data = ByteBuffer.wrap(head);
            if (head.length > 4 && data.getShort(0) == (short) 0xFFD8) {
                int at = 2;
                while (at + 4 <= head.length && head[at] == (byte) 0xFF) {
                    int marker = head[at + 1] & 0xFF;
                    int length = data.getShort(at + 2) & 0xFFFF;
                    if (marker == 0xE1 && data.getInt(at + 4) == 0x45786966) { // "Exif"
                        return tiffOrientation(head, at + 10);
                    }
                    if (marker == 0xDA) {
                        break;
                    }
                    at += 2 + length;
                }
            } else if (head.length > 8 && data.getInt(0) == 0x89504E47) {
                long at = 8;
                while (at + 8 <= head.length) {
                    int length = data.getInt((int) at);
                    if (data.getInt((int) at + 4) == 0x65584966) { // "eXIf"
                        return tiffOrientation(head, (int) at + 8);
                    }
                    at += 12L + length;
                }
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return 1;
        }
        return 1;
    }

    private static int tiffOrientation(byte[] head, int start) {
        ByteBuffer tiff = ByteBuffer.wrap(head, start, head.length - start).slice()
                .order(head[start] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if ((tiff.getShort(entry) & 0xFFFF) == 0x0112) {
                return tiff.getShort(entry + 8);
            }
        }
        return 1;
    }
}
