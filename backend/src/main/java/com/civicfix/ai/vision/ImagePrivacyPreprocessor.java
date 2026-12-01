package com.civicfix.ai.vision;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Stage B/G Privacy Preprocessor:
 * Generates an in-memory sanitized derivative of citizen complaint photos
 * before transmission to external AI model providers (Gemini / xAI).
 * 
 * Capabilities & Guarantees:
 * 1. Strips all EXIF, IPTC, and XMP metadata (GPS coordinates, camera model, timestamps) via raster re-encoding.
 * 2. Applies peripheral boundary masking over bottom-left camera timestamp/device banner zones.
 * 3. STRICTLY PRESERVES ORIGINAL RAW EVIDENCE PHOTOGRAPH UNCHANGED IN STORAGE.
 * 4. Fails safe: If decoding or rasterization fails, flags fallback to deterministic text triage.
 * 
 * Explicit Operational Limitations:
 * - Does NOT perform machine-learning face or license-plate bounding-box detection (no OpenCV or ML dependencies in classpath).
 * - Must NOT be described as full visual image anonymization.
 */
@Component
public class ImagePrivacyPreprocessor {

    private static final Logger log = LoggerFactory.getLogger(ImagePrivacyPreprocessor.class);

    public record RedactionResult(
            byte[] derivativeBytes,
            String mimeType,
            boolean exifStripped,
            boolean peripheralMasked,
            boolean success,
            String errorMessage
    ) {
        public static RedactionResult failure(String errorMessage) {
            return new RedactionResult(null, null, false, false, false, errorMessage);
        }
    }

    /**
     * Sanitizes raw photo bytes into an EXIF-free, boundary-masked derivative.
     * 
     * @param rawBytes Original unchanged evidence photo bytes from storage.
     * @param targetMimeType MIME type ("image/jpeg" or "image/png").
     * @return RedactionResult containing derivative bytes.
     */
    public RedactionResult preprocessForExternalAi(byte[] rawBytes, String targetMimeType) {
        if (rawBytes == null || rawBytes.length == 0) {
            return RedactionResult.failure("Photo bytes are empty or null");
        }

        try {
            // Read raw bytes into pixel raster (this inherently strips EXIF metadata headers)
            ByteArrayInputStream in = new ByteArrayInputStream(rawBytes);
            BufferedImage original = ImageIO.read(in);
            if (original == null) {
                log.warn("ImageIO unable to decode photo bytes for AI privacy preprocessing");
                return RedactionResult.failure("Unsupported or corrupted image format");
            }

            int width = original.getWidth();
            int height = original.getHeight();

            // Create a clean RGB derivative image
            BufferedImage derivative = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = derivative.createGraphics();

            try {
                // High-quality rendering hints
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(original, 0, 0, width, height, null);

                // Privacy protection: Apply protective peripheral watermark/timestamp boundary masking
                applyPeripheralBoundaryMasking(g, width, height);
            } finally {
                g.dispose();
            }

            // Encode sanitized derivative to clean stream without EXIF/IPTC segments
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            String formatName = "image/png".equalsIgnoreCase(targetMimeType) ? "png" : "jpeg";
            boolean written = ImageIO.write(derivative, formatName, out);
            if (!written) {
                // Fallback to jpeg writer
                out.reset();
                ImageIO.write(derivative, "jpeg", out);
                formatName = "jpeg";
            }

            byte[] sanitizedBytes = out.toByteArray();
            log.info("Successfully preprocessed photo for AI: original {} bytes -> sanitized derivative {} bytes (EXIF stripped)",
                    rawBytes.length, sanitizedBytes.length);

            return new RedactionResult(
                    sanitizedBytes,
                    "image/" + formatName,
                    true,
                    true,
                    true,
                    null
            );

        } catch (Throwable t) {
            log.warn("Image privacy preprocessing encountered exception: {}", t.getMessage());
            return RedactionResult.failure("Image preprocessing exception: " + t.getMessage());
        }
    }

    /**
     * Applies peripheral boundary masking over bottom-left camera metadata/timestamp banner area.
     * Note: This masks peripheral device metadata, NOT ML face/license-plate recognition.
     */
    private void applyPeripheralBoundaryMasking(Graphics2D g, int width, int height) {
        // Redact metadata watermarks often embedded by camera apps in bottom-left or top-right
        int stampHeight = Math.max(12, height / 40);
        int stampWidth = Math.max(80, width / 4);

        g.setColor(new Color(20, 20, 20, 220));
        // Mask bottom-left metadata banner area
        g.fillRect(0, height - stampHeight, stampWidth, stampHeight);
    }
}
