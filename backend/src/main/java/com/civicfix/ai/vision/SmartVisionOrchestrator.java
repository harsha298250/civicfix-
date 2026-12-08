package com.civicfix.ai.vision;

import com.civicfix.ai.dto.AiTriageResult;
import com.civicfix.ai.triage.DeterministicTriageEngine;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * Stage 2.8 Vision Fusion Orchestrator.
 * Combines Local CivicFix YOLO11n detections, Optional External Gemini Vision
 * (only when externalConsent=true), and Deterministic Text Triage without false certainty.
 */
@Service
public class SmartVisionOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SmartVisionOrchestrator.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final VisionTriageProperties visionProperties;
    private final GeminiGeneralVisionService geminiGeneralVisionService;
    private final DeterministicTriageEngine deterministicTriageEngine;
    private final HttpClient httpClient;

    @Autowired
    public SmartVisionOrchestrator(
            @Autowired(required = false) VisionTriageProperties visionProperties,
            GeminiGeneralVisionService geminiGeneralVisionService,
            DeterministicTriageEngine deterministicTriageEngine) {
        this(
                visionProperties,
                geminiGeneralVisionService,
                deterministicTriageEngine,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
        );
    }

    public SmartVisionOrchestrator(
            VisionTriageProperties visionProperties,
            GeminiGeneralVisionService geminiGeneralVisionService,
            DeterministicTriageEngine deterministicTriageEngine,
            HttpClient httpClient) {
        this.visionProperties = visionProperties;
        this.geminiGeneralVisionService = geminiGeneralVisionService;
        this.deterministicTriageEngine = deterministicTriageEngine;
        this.httpClient = httpClient;
    }

    public SmartVisionAnalysisResponse analyze(
            byte[] imageBytes,
            String mimeType,
            boolean externalConsent,
            String title,
            String description,
            Double pixelsPerCm,
            String calibrationMethod) {

        SmartVisionAnalysisResponse response = new SmartVisionAnalysisResponse();

        // 1. Local CivicFix YOLO11n inference
        SmartVisionAnalysisResponse.LocalYoloResult yolo = callLocalYoloService(imageBytes, pixelsPerCm, calibrationMethod);
        response.setLocalAiAnalysis(yolo);

        // 2. Optional External Gemini Vision (strictly gated by explicit externalConsent)
        SmartVisionAnalysisResponse.ExternalVisionResult gemini =
                geminiGeneralVisionService.analyzeScene(imageBytes, mimeType, externalConsent);
        response.setExternalVisionAnalysis(gemini);

        // 3. Existing Deterministic Text Triage (when title or description is supplied)
        AiTriageResult textTriage = null;
        if ((title != null && !title.isBlank()) || (description != null && !description.isBlank())) {
            textTriage = deterministicTriageEngine.evaluate(title, description, null, null);
        }
        response.setTextTriage(textTriage);

        // 4. Transparent Fusion without false certainty
        response.setFusion(fuseResults(yolo, gemini, textTriage));
        return response;
    }

    SmartVisionAnalysisResponse.LocalYoloResult callLocalYoloService(
            byte[] imageBytes,
            Double pixelsPerCm,
            String calibrationMethod) {
        SmartVisionAnalysisResponse.LocalYoloResult result = new SmartVisionAnalysisResponse.LocalYoloResult();
        if (visionProperties == null || visionProperties.getLocalServiceUrl() == null
                || visionProperties.getLocalServiceUrl().isBlank()) {
            result.setStatus("UNAVAILABLE");
            result.setErrorMessage("Local CivicFix AI service URL is not configured; manual complaint submission remains available.");
            return result;
        }

        try {
            String baseUrl = visionProperties.getLocalServiceUrl().replaceAll("/+$", "");
            String boundary = "----CivicFixVision" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            baos.write("Content-Disposition: form-data; name=\"file\"; filename=\"evidence.jpg\"\r\n".getBytes(StandardCharsets.UTF_8));
            baos.write("Content-Type: image/jpeg\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            baos.write(imageBytes);
            baos.write("\r\n".getBytes(StandardCharsets.UTF_8));

            if (pixelsPerCm != null && pixelsPerCm > 0 && calibrationMethod != null && !calibrationMethod.isBlank()) {
                baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                baos.write("Content-Disposition: form-data; name=\"pixels_per_cm\"\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                baos.write(String.valueOf(pixelsPerCm).getBytes(StandardCharsets.UTF_8));
                baos.write("\r\n".getBytes(StandardCharsets.UTF_8));

                baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                baos.write("Content-Disposition: form-data; name=\"calibration_method\"\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                baos.write(calibrationMethod.getBytes(StandardCharsets.UTF_8));
                baos.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            baos.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            int timeoutMs = Math.max(5000, visionProperties.getTimeoutMs());
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/analyze"))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()));

            if (visionProperties.getLocalServiceSecret() != null && !visionProperties.getLocalServiceSecret().isBlank()) {
                reqBuilder.header("X-AI-Service-Secret", visionProperties.getLocalServiceSecret().trim());
            }

            HttpResponse<String> httpResp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (httpResp.statusCode() != 200) {
                result.setStatus("UNAVAILABLE");
                result.setErrorMessage("Local CivicFix AI service returned HTTP " + httpResp.statusCode() + ".");
                return result;
            }

            return parseLocalYoloJson(httpResp.body());
        } catch (HttpTimeoutException ex) {
            log.warn("Local AI service timed out: {}", ex.getMessage());
            result.setStatus("TIMEOUT");
            result.setErrorMessage("Local CivicFix AI service timed out; you can retry or submit manually.");
            return result;
        } catch (Exception ex) {
            log.warn("Local AI service call failed: {}", ex.getMessage());
            result.setStatus("UNAVAILABLE");
            result.setErrorMessage("Local CivicFix AI service is temporarily unreachable; manual submission remains available.");
            return result;
        }
    }

    private SmartVisionAnalysisResponse.LocalYoloResult parseLocalYoloJson(String body) throws Exception {
        JsonNode root = MAPPER.readTree(body);
        SmartVisionAnalysisResponse.LocalYoloResult res = new SmartVisionAnalysisResponse.LocalYoloResult();
        res.setStatus(root.path("analysis_status").asText("NO_ISSUE_DETECTED"));
        String modelName = root.path("model_name").asText("Ank0805/waste-pothole-manhole-detection");
        String modelVersion = root.path("model_version").asText("yolo11n-1.0");
        res.setModelId(modelName + "@" + modelVersion);
        res.setImageQuality(root.path("image_quality").asText("GOOD"));
        res.setImageWidth(root.path("image_width").asInt(0));
        res.setImageHeight(root.path("image_height").asInt(0));
        res.setDetectionCount(root.path("detection_count").asInt(0));
        if (!root.path("primary_category").isMissingNode() && !root.path("primary_category").isNull()) {
            res.setPrimaryCategory(root.path("primary_category").asText());
        }
        if (!root.path("top_confidence").isMissingNode() && !root.path("top_confidence").isNull()) {
            res.setTopConfidence(root.path("top_confidence").asDouble());
        }
        res.setSeverity(root.path("severity").asText("INCONCLUSIVE"));
        res.setSeverityExplanation(root.path("severity_explanation").asText(""));

        List<String> warnings = new ArrayList<>();
        root.path("quality_warnings").forEach(w -> warnings.add(w.asText()));
        res.setQualityWarnings(warnings);

        List<String> actions = new ArrayList<>();
        root.path("recommended_actions").forEach(a -> actions.add(a.asText()));
        res.setRecommendedActions(actions);

        res.setDetections(parseDetections(root.path("detections")));
        res.setLowConfidenceDetections(parseDetections(root.path("low_confidence_detections")));
        return res;
    }

    private List<SmartVisionAnalysisResponse.YoloDetection> parseDetections(JsonNode arr) {
        List<SmartVisionAnalysisResponse.YoloDetection> list = new ArrayList<>();
        if (arr == null || !arr.isArray()) return list;
        for (JsonNode n : arr) {
            SmartVisionAnalysisResponse.YoloDetection d = new SmartVisionAnalysisResponse.YoloDetection();
            d.setDetectionId(n.path("detection_id").asText(""));
            d.setCategory(n.path("category").asText(""));
            d.setConfidence(n.path("confidence").asDouble(0.0));
            d.setDetectionStatus(n.path("detection_status").asText("CONFIRMED"));
            d.setModelId(n.path("model_id").asText(""));

            JsonNode bb = n.path("bounding_box");
            d.setXmin(bb.path("xmin").asDouble(0));
            d.setYmin(bb.path("ymin").asDouble(0));
            d.setXmax(bb.path("xmax").asDouble(0));
            d.setYmax(bb.path("ymax").asDouble(0));

            JsonNode nb = n.path("normalized_box");
            d.setNormXmin(nb.path("xmin").asDouble(0));
            d.setNormYmin(nb.path("ymin").asDouble(0));
            d.setNormXmax(nb.path("xmax").asDouble(0));
            d.setNormYmax(nb.path("ymax").asDouble(0));

            d.setPixelWidth(n.path("pixel_width").asInt(0));
            d.setPixelHeight(n.path("pixel_height").asInt(0));
            d.setPixelArea(n.path("pixel_area").asInt(0));
            d.setImageAreaPercent(n.path("image_area_percent").asDouble(0));

            JsonNode pm = n.path("physical_measurement");
            d.setMeasurementLabel(pm.path("measurement_label").asText("Pixel estimate"));
            d.setCalibrated(pm.path("calibrated").asBoolean(false));
            if (!pm.path("length_cm").isMissingNode() && !pm.path("length_cm").isNull()) {
                d.setLengthCm(pm.path("length_cm").asDouble());
            }
            if (!pm.path("width_cm").isMissingNode() && !pm.path("width_cm").isNull()) {
                d.setWidthCm(pm.path("width_cm").asDouble());
            }
            if (!pm.path("visible_area_cm2").isMissingNode() && !pm.path("visible_area_cm2").isNull()) {
                d.setAreaCm2(pm.path("visible_area_cm2").asDouble());
            }
            d.setMeasurementMessage(pm.path("message").asText(""));
            list.add(d);
        }
        return list;
    }

    SmartVisionAnalysisResponse.FusionResult fuseResults(
            SmartVisionAnalysisResponse.LocalYoloResult yolo,
            SmartVisionAnalysisResponse.ExternalVisionResult gemini,
            AiTriageResult textTriage) {

        SmartVisionAnalysisResponse.FusionResult fusion = new SmartVisionAnalysisResponse.FusionResult();
        fusion.setCitizenConfirmationRequired(true);
        fusion.setSubmissionAllowed(true);

        String yoloMappedCategory = mapYoloClassToCivicCategory(yolo.getPrimaryCategory());
        boolean yoloConfirmed = "CONFIRMED_DETECTION".equals(yolo.getStatus()) && yoloMappedCategory != null;
        boolean yoloUnavailable = "UNAVAILABLE".equals(yolo.getStatus()) || "TIMEOUT".equals(yolo.getStatus());

        boolean geminiCompleted = "COMPLETED".equals(gemini.getStatus());
        String geminiCat = geminiCompleted ? gemini.getSuggestedCategory() : null;
        boolean geminiPositive = geminiCompleted && gemini.isRelevantToCivicComplaint()
                && geminiCat != null && !"NONE".equalsIgnoreCase(geminiCat) && !"UNKNOWN".equalsIgnoreCase(geminiCat);

        // Measurement availability
        if (yoloConfirmed && !yolo.getDetections().isEmpty()) {
            SmartVisionAnalysisResponse.YoloDetection primary = yolo.getDetections().get(0);
            fusion.setMeasurementAvailability(primary.isCalibrated() ? "Calibrated estimate" : "Pixel estimate");
        } else {
            fusion.setMeasurementAvailability("Not measurable");
        }

        // Case 1: Both unavailable
        if (yoloUnavailable && !geminiCompleted) {
            fusion.setAgreementStatus("AI_UNAVAILABLE");
            fusion.setResultState("AI_SERVICE_UNAVAILABLE");
            fusion.setSuggestedCategory(textTriage != null ? textTriage.getDetectedCategory() : null);
            fusion.setSuggestedDescription(null);
            fusion.setFusionSummary("Automated vision analysis is currently unavailable. You can still select a category and submit your complaint manually.");
            return fusion;
        }

        // Case 2: Both completed & positive
        if (yoloConfirmed && geminiCompleted) {
            if (!gemini.isRelevantToCivicComplaint() || "NONE".equalsIgnoreCase(geminiCat)) {
                fusion.setAgreementStatus("DISAGREEMENT");
                fusion.setResultState("UNCERTAIN");
                fusion.setSuggestedCategory(yoloMappedCategory);
                fusion.setDisagreementDetails(
                        "Model disagreement: Local YOLO11n detected '" + yolo.getPrimaryCategory()
                        + "' (confidence " + formatPct(yolo.getTopConfidence()) + "), whereas External Gemini Vision assessed the scene as '"
                        + gemini.getPossibleCivicIssue() + "'. Please confirm the correct category.");
                fusion.setFusionSummary(fusion.getDisagreementDetails());
                fusion.setSuggestedDescription(gemini.getSceneDescription());
                return fusion;
            }
            if (yoloMappedCategory.equalsIgnoreCase(geminiCat)) {
                fusion.setAgreementStatus("AGREE");
                fusion.setResultState("ISSUE_DETECTED");
                fusion.setSuggestedCategory(yoloMappedCategory);
                fusion.setSuggestedDescription(gemini.getSceneDescription());
                fusion.setFusionSummary(
                        "Local YOLO11n (" + yolo.getPrimaryCategory() + ", " + formatPct(yolo.getTopConfidence())
                        + ") and External Gemini Vision (" + gemini.getPossibleCivicIssue()
                        + ") both suggest " + yoloMappedCategory + ". Please confirm before submitting.");
                return fusion;
            }
            fusion.setAgreementStatus("DISAGREEMENT");
            fusion.setResultState("UNCERTAIN");
            fusion.setSuggestedCategory(yoloMappedCategory);
            fusion.setSuggestedDescription(gemini.getSceneDescription());
            fusion.setDisagreementDetails(
                    "Model disagreement: Local YOLO11n detected '" + yolo.getPrimaryCategory()
                    + "' -> " + yoloMappedCategory + " (" + formatPct(yolo.getTopConfidence())
                    + "), while External Gemini Vision suggested '" + gemini.getPossibleCivicIssue()
                    + "' -> " + geminiCat + ". Neither model is silently overridden; please confirm.");
            fusion.setFusionSummary(fusion.getDisagreementDetails());
            return fusion;
        }

        // Case 3: YOLO confirmed, Gemini not consented / unavailable / timed out
        if (yoloConfirmed) {
            fusion.setAgreementStatus("PARTIAL_LOCAL_ONLY");
            fusion.setResultState("ISSUE_DETECTED");
            fusion.setSuggestedCategory(yoloMappedCategory);
            fusion.setSuggestedDescription("Detected " + yolo.getPrimaryCategory().replace('_', ' ')
                    + " (" + formatPct(yolo.getTopConfidence()) + " confidence via local YOLO11n).");
            fusion.setFusionSummary(
                    "Local YOLO11n detected " + yolo.getPrimaryCategory() + " (" + formatPct(yolo.getTopConfidence())
                    + "). External Gemini status: " + gemini.getStatus() + ". Citizen confirmation required.");
            return fusion;
        }

        // Case 4: YOLO found nothing (it only supports pothole, open_manhole, waste_pile), Gemini found a civic issue
        if (geminiPositive) {
            fusion.setAgreementStatus("COMPLEMENTARY_GENERAL_VISION");
            fusion.setResultState("ISSUE_DETECTED");
            fusion.setSuggestedCategory(geminiCat);
            fusion.setSuggestedDescription(gemini.getSceneDescription());
            fusion.setFusionSummary(
                    "Local YOLO11n checks only potholes, open manholes, and waste piles (none confirmed). "
                    + "External Gemini Vision identified '" + gemini.getPossibleCivicIssue() + "' -> " + geminiCat
                    + ". Please confirm the category.");
            return fusion;
        }

        // Case 5: Unsuitable image quality
        if ("UNSUITABLE_IMAGE".equals(yolo.getStatus())) {
            fusion.setAgreementStatus("UNSUITABLE_IMAGE");
            fusion.setResultState("IMAGE_QUALITY_INSUFFICIENT");
            fusion.setFusionSummary("Image quality warnings detected (" + yolo.getImageQuality()
                    + "). Retake a clearer, well-lit photo or submit manually.");
            return fusion;
        }

        // Case 6: No issue detected by either model
        if ("LOW_CONFIDENCE_ONLY".equals(yolo.getStatus())) {
            fusion.setAgreementStatus("NO_ISSUE_DETECTED");
            fusion.setResultState("UNCERTAIN");
            fusion.setSuggestedDescription(geminiCompleted ? gemini.getSceneDescription() : null);
            fusion.setFusionSummary(
                    "Candidate defect detections fell below confirmation threshold; results are uncertain. "
                    + "Please verify visually and select the category manually.");
            return fusion;
        }
        fusion.setAgreementStatus("NO_ISSUE_DETECTED");
        fusion.setResultState("NO_SUPPORTED_ISSUE_DETECTED");
        fusion.setSuggestedDescription(geminiCompleted ? gemini.getSceneDescription() : null);
        fusion.setFusionSummary(
                "No supported civic issue was confirmed by automated vision (this does not prove no defect exists; oblique street angles or water-filled potholes may be missed). "
                + "Please select the category and describe the issue manually.");
        return fusion;
    }

    static String mapYoloClassToCivicCategory(String yoloClass) {
        if (yoloClass == null) return null;
        return switch (yoloClass.toLowerCase(Locale.ROOT).trim()) {
            case "pothole" -> "ROADS";
            case "open_manhole" -> "DRAINAGE";
            case "waste_pile" -> "GARBAGE";
            default -> null;
        };
    }

    private static String formatPct(Double conf) {
        if (conf == null) return "N/A";
        return Math.round(conf * 100) + "%";
    }
}
