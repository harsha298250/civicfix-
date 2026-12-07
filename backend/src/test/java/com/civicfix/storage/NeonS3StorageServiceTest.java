package com.civicfix.storage;

import com.civicfix.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeonS3StorageServiceTest {

    @Test
    void sanitizeAndStripMetadataReencodesValidPngAndJpegAndStripsEmbeddedMetadata() throws Exception {
        NeonS3StorageService service = new NeonS3StorageService((LocalStorageService) null);
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        ImageIO.write(img, "png", pngOut);

        // Inject a synthetic tEXt chunk ("EXIF_GPS=13.0827,80.2707") before IEND to verify stripping
        byte[] cleanPng = pngOut.toByteArray();
        byte[] pngWithMetadata = injectPngTextChunk(cleanPng, "Comment", "EXIF_GPS=13.0827,80.2707");
        String withMetaText = new String(pngWithMetadata, StandardCharsets.ISO_8859_1);
        assertTrue(withMetaText.contains("EXIF_GPS=13.0827,80.2707"));

        long startNs = System.nanoTime();
        byte[] sanitizedPng = service.sanitizeAndStripMetadata(pngWithMetadata, "png");
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertTrue(sanitizedPng.length > 0);
        assertTrue(elapsedMs < 2000, "PNG sanitization took too long: " + elapsedMs + "ms");
        String sanitizedText = new String(sanitizedPng, StandardCharsets.ISO_8859_1);
        assertFalse(sanitizedText.contains("EXIF_GPS=13.0827,80.2707"), "Embedded metadata must be stripped");

        ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", jpgOut);
        byte[] sanitizedJpg = service.sanitizeAndStripMetadata(jpgOut.toByteArray(), "jpg");
        assertTrue(sanitizedJpg.length > 0);
    }

    @Test
    void sanitizeAndStripMetadataRejectsOversizedDecompressionBombDimensionsBeforeAllocation() {
        NeonS3StorageService service = new NeonS3StorageService((LocalStorageService) null);
        // Minimal PNG signature + 10,000 x 10,000 (100MP > 40MP limit) IHDR header
        byte[] ihdrData = ByteBuffer.allocate(13)
                .putInt(10_000)
                .putInt(10_000)
                .put((byte) 8)
                .put((byte) 2)
                .put((byte) 0)
                .put((byte) 0)
                .put((byte) 0)
                .array();
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        bomb.writeBytes(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        writePngChunk(bomb, "IHDR", ihdrData);
        writePngChunk(bomb, "IEND", new byte[0]);

        BadRequestException ex = assertThrows(
                BadRequestException.class,
                () -> service.sanitizeAndStripMetadata(bomb.toByteArray(), "png")
        );
        assertTrue(ex.getMessage().contains("40 megapixels"));
    }

    @Test
    void sanitizeAndStripMetadataRejectsCorruptedBytesAndUnsanitizedRawWebp() {
        NeonS3StorageService service = new NeonS3StorageService((LocalStorageService) null);
        byte[] garbage = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05};

        assertThrows(BadRequestException.class, () -> service.sanitizeAndStripMetadata(garbage, "jpg"));
        assertThrows(BadRequestException.class, () -> service.sanitizeAndStripMetadata(garbage, "png"));

        byte[] riffWebp = new byte[]{0x52, 0x49, 0x46, 0x46, 0x00, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50};
        BadRequestException webpEx = assertThrows(
                BadRequestException.class,
                () -> service.sanitizeAndStripMetadata(riffWebp, "webp")
        );
        assertTrue(webpEx.getMessage().contains("WebP"));
    }

    private static byte[] injectPngTextChunk(byte[] pngBytes, String key, String value) {
        int iendOffset = pngBytes.length - 12;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(pngBytes, 0, iendOffset);
        byte[] keyBytes = key.getBytes(StandardCharsets.ISO_8859_1);
        byte[] valBytes = value.getBytes(StandardCharsets.ISO_8859_1);
        byte[] payload = new byte[keyBytes.length + 1 + valBytes.length];
        System.arraycopy(keyBytes, 0, payload, 0, keyBytes.length);
        payload[keyBytes.length] = 0;
        System.arraycopy(valBytes, 0, payload, keyBytes.length + 1, valBytes.length);
        writePngChunk(out, "tEXt", payload);
        out.write(pngBytes, iendOffset, 12);
        return out.toByteArray();
    }

    private static void writePngChunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(typeBytes);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}
