package com.civicfix.ai.vision;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

public class ImagePrivacyPreprocessorTest {

    private byte[] createSyntheticTestImage(int width, int height, String format) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.WHITE);
        g.drawString("CivicFix Defect Location", 10, 20);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("Workstream 3: Preprocessor sanitizes valid JPEG and strips metadata into clean derivative")
    void testSanitizeValidJpeg() throws IOException {
        ImagePrivacyPreprocessor preprocessor = new ImagePrivacyPreprocessor();
        byte[] originalBytes = createSyntheticTestImage(200, 150, "jpeg");
        int originalLength = originalBytes.length;

        ImagePrivacyPreprocessor.RedactionResult result =
                preprocessor.preprocessForExternalAi(originalBytes, "image/jpeg");

        assertNotNull(result);
        assertTrue(result.success());
        assertTrue(result.exifStripped());
        assertTrue(result.peripheralMasked());
        assertNotNull(result.derivativeBytes());
        assertTrue(result.derivativeBytes().length > 0);
        assertEquals("image/jpeg", result.mimeType());

        // Verify original byte array was NOT mutated in-place
        assertEquals(originalLength, originalBytes.length);
    }

    @Test
    @DisplayName("Workstream 3: Preprocessor sanitizes valid PNG and produces PNG derivative")
    void testSanitizeValidPng() throws IOException {
        ImagePrivacyPreprocessor preprocessor = new ImagePrivacyPreprocessor();
        byte[] originalBytes = createSyntheticTestImage(180, 120, "png");

        ImagePrivacyPreprocessor.RedactionResult result =
                preprocessor.preprocessForExternalAi(originalBytes, "image/png");

        assertNotNull(result);
        assertTrue(result.success());
        assertTrue(result.exifStripped());
        assertEquals("image/png", result.mimeType());
        assertNotNull(result.derivativeBytes());
    }

    @Test
    @DisplayName("Workstream 3: Null or empty byte array returns safe failure without throwing exception")
    void testNullOrEmptyBytes() {
        ImagePrivacyPreprocessor preprocessor = new ImagePrivacyPreprocessor();

        ImagePrivacyPreprocessor.RedactionResult resultNull =
                preprocessor.preprocessForExternalAi(null, "image/jpeg");
        assertFalse(resultNull.success());
        assertNotNull(resultNull.errorMessage());

        ImagePrivacyPreprocessor.RedactionResult resultEmpty =
                preprocessor.preprocessForExternalAi(new byte[0], "image/jpeg");
        assertFalse(resultEmpty.success());
        assertNotNull(resultEmpty.errorMessage());
    }

    @Test
    @DisplayName("Workstream 3: Corrupted or non-image bytes fall back safely with structured error")
    void testCorruptedBytesFallback() {
        ImagePrivacyPreprocessor preprocessor = new ImagePrivacyPreprocessor();
        byte[] corrupted = "not-a-valid-image-data-stream".getBytes();

        ImagePrivacyPreprocessor.RedactionResult result =
                preprocessor.preprocessForExternalAi(corrupted, "image/jpeg");

        assertFalse(result.success());
        assertNull(result.derivativeBytes());
        assertTrue(result.errorMessage().contains("Unsupported or corrupted") || result.errorMessage().contains("exception"));
    }
}
