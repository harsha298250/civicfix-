package com.civicfix.ai.vision;

import com.civicfix.common.ApiResponse;
import com.civicfix.common.exception.BadRequestException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Set;

/**
 * Authenticated citizen/staff Smart Vision pre-submission endpoint.
 * Strictly separates Local CivicFix YOLO11n analysis from Optional External Gemini Vision (requires externalConsent=true).
 */
@RestController
@RequestMapping("/api/ai/vision")
public class SmartVisionController {

    private static final long MAX_UPLOAD_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/jpeg", "image/jpg", "image/png", "image/webp");

    private final SmartVisionOrchestrator orchestrator;

    public SmartVisionController(SmartVisionOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping(value = "/analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<SmartVisionAnalysisResponse>> analyzePhoto(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "externalConsent", defaultValue = "false") boolean externalConsent,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "pixelsPerCm", required = false) Double pixelsPerCm,
            @RequestParam(value = "calibrationMethod", required = false) String calibrationMethod) throws IOException {

        if (file == null || file.isEmpty()) {
            throw new BadRequestException("A photograph is required for Smart Vision analysis.");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new BadRequestException("Uploaded image exceeds the 10 MB maximum limit.");
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "image/jpeg";
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new BadRequestException("Unsupported image format. Please upload a JPEG, PNG, or WEBP photograph.");
        }

        SmartVisionAnalysisResponse result = orchestrator.analyze(
                file.getBytes(),
                contentType,
                externalConsent,
                title,
                description,
                pixelsPerCm,
                calibrationMethod
        );
        return ResponseEntity.ok(ApiResponse.success(result));
    }
}
