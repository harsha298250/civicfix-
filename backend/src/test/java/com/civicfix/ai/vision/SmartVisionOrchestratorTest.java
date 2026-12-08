package com.civicfix.ai.vision;

import com.civicfix.ai.triage.DeterministicTriageEngine;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmartVisionOrchestratorTest {

    private byte[] createValidJpeg() throws Exception {
        BufferedImage img = new BufferedImage(160, 160, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    @SuppressWarnings("unchecked")
    @Test
    void externalGeminiNeverCalledWithoutExplicitConsent() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("dummy-key-for-unit-test");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "model_name": "Ank0805/waste-pothole-manhole-detection",
                  "model_version": "yolo11n-1.0",
                  "image_width": 160,
                  "image_height": 160,
                  "image_quality": "GOOD",
                  "quality_warnings": [],
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "pothole",
                  "top_confidence": 0.91,
                  "severity": "HIGH",
                  "severity_explanation": "Pothole detected",
                  "recommended_actions": ["Schedule asphalt patch"],
                  "detections": [{
                    "detection_id": "d1",
                    "category": "pothole",
                    "confidence": 0.91,
                    "detection_status": "CONFIRMED",
                    "model_id": "Ank0805/waste-pothole-manhole-detection@yolo11n-1.0",
                    "bounding_box": {"xmin": 10, "ymin": 10, "xmax": 100, "ymax": 100},
                    "normalized_box": {"xmin": 0.06, "ymin": 0.06, "xmax": 0.62, "ymax": 0.62},
                    "pixel_width": 90,
                    "pixel_height": 90,
                    "pixel_area": 8100,
                    "image_area_percent": 31.6,
                    "physical_measurement": {"calibrated": false, "measurement_label": "Pixel estimate", "message": "Uncalibrated"}
                  }],
                  "low_confidence_detections": []
                }
                """);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(yoloResp);

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);

        SmartVisionAnalysisResponse res = orchestrator.analyze(createValidJpeg(), "image/jpeg", false, "", "", null, null);

        assertEquals("CONFIRMED_DETECTION", res.getLocalAiAnalysis().getStatus());
        assertEquals("NOT_REQUESTED_NO_CONSENT", res.getExternalVisionAnalysis().getStatus());
        assertFalse(res.getExternalVisionAnalysis().isConsented());
        assertEquals("PARTIAL_LOCAL_ONLY", res.getFusion().getAgreementStatus());
        assertEquals("ROADS", res.getFusion().getSuggestedCategory());
        assertEquals("Pixel estimate", res.getFusion().getMeasurementAvailability());
        // Only 1 HTTP call (local YOLO), zero calls to Gemini
        verify(mockHttp, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void modelDisagreementSurfacedWithoutSilentOverride() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("dummy-key-for-unit-test");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "pothole",
                  "top_confidence": 0.88,
                  "detections": [],
                  "low_confidence_detections": []
                }
                """);

        HttpResponse<String> geminiResp = Mockito.mock(HttpResponse.class);
        when(geminiResp.statusCode()).thenReturn(200);
        when(geminiResp.body()).thenReturn("""
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\\"sceneDescription\\":\\"Group of pedestrians on sidewalk\\",\\"visibleObjects\\":[\\"people\\"],\\"possibleCivicIssue\\":\\"Unrelated photograph\\",\\"suggestedCategory\\":\\"NONE\\",\\"supportingObservations\\":[\\"No road defect visible\\"],\\"confidence\\":0.9,\\"uncertaintyNote\\":\\"People visible\\",\\"imageQuality\\":\\"GOOD\\",\\"relevantToCivicComplaint\\":false,\\"humanConfirmationRequired\\":true}"
                      }]
                    }
                  }]
                }
                """);

        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(yoloResp)
                .thenReturn(geminiResp);

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);

        SmartVisionAnalysisResponse res = orchestrator.analyze(createValidJpeg(), "image/jpeg", true, "", "", null, null);

        assertEquals("DISAGREEMENT", res.getFusion().getAgreementStatus());
        assertNotNull(res.getFusion().getDisagreementDetails());
        assertTrue(res.getFusion().getDisagreementDetails().contains("Model disagreement"));
        assertTrue(res.getFusion().isCitizenConfirmationRequired());
    }

    @SuppressWarnings("unchecked")
    @Test
    void geminiTimeoutRetainsLocalYoloAndAllowsSubmission() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("dummy-key-for-unit-test");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "waste_pile",
                  "top_confidence": 0.84,
                  "detections": [],
                  "low_confidence_detections": []
                }
                """);

        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(yoloResp)
                .thenThrow(new HttpTimeoutException("Gemini timed out"));

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);

        SmartVisionAnalysisResponse res = orchestrator.analyze(createValidJpeg(), "image/jpeg", true, "", "", null, null);

        assertEquals("TIMEOUT", res.getExternalVisionAnalysis().getStatus());
        assertEquals("PARTIAL_LOCAL_ONLY", res.getFusion().getAgreementStatus());
        assertEquals("GARBAGE", res.getFusion().getSuggestedCategory());
        assertTrue(res.getFusion().isSubmissionAllowed());
    }

    @Test
    void bothAiUnavailableStillAllowsManualComplaintSubmission() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(false);
        props.setLocalServiceUrl("");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);

        SmartVisionAnalysisResponse res = orchestrator.analyze(createValidJpeg(), "image/jpeg", false, "Broken streetlight", "Dark street", null, null);

        assertEquals("UNAVAILABLE", res.getLocalAiAnalysis().getStatus());
        assertEquals("AI_UNAVAILABLE", res.getFusion().getAgreementStatus());
        assertTrue(res.getFusion().isSubmissionAllowed());
    }

    @SuppressWarnings("unchecked")
    @Test
    void geminiStatusDistinguishesDisabledMissingCredentialsAndApiError() throws Exception {
        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "pothole",
                  "top_confidence": 0.9,
                  "detections": [],
                  "low_confidence_detections": []
                }
                """);
        HttpResponse<String> geminiErrResp = Mockito.mock(HttpResponse.class);
        when(geminiErrResp.statusCode()).thenReturn(404);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(yoloResp)
                .thenReturn(yoloResp)
                .thenReturn(yoloResp)
                .thenReturn(geminiErrResp);

        // 1. Disabled on server
        VisionTriageProperties p1 = new VisionTriageProperties();
        p1.setEnabled(false);
        p1.setLocalServiceUrl("http://localhost:8001");
        SmartVisionOrchestrator o1 = new SmartVisionOrchestrator(p1, new GeminiGeneralVisionService(p1, new ImagePrivacyPreprocessor(), mockHttp), new DeterministicTriageEngine(), mockHttp);
        SmartVisionAnalysisResponse r1 = o1.analyze(createValidJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("DISABLED_ON_SERVER", r1.getExternalVisionAnalysis().getStatus());
        assertEquals("CONFIRMED_DETECTION", r1.getLocalAiAnalysis().getStatus());

        // 2. Missing credentials
        VisionTriageProperties p2 = new VisionTriageProperties();
        p2.setEnabled(true);
        p2.setGoogleApiKey("");
        p2.setLocalServiceUrl("http://localhost:8001");
        SmartVisionOrchestrator o2 = new SmartVisionOrchestrator(p2, new GeminiGeneralVisionService(p2, new ImagePrivacyPreprocessor(), mockHttp), new DeterministicTriageEngine(), mockHttp);
        SmartVisionAnalysisResponse r2 = o2.analyze(createValidJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("MISSING_CREDENTIALS", r2.getExternalVisionAnalysis().getStatus());
        assertEquals("CONFIRMED_DETECTION", r2.getLocalAiAnalysis().getStatus());

        // 3. Upstream API error (e.g. HTTP 404)
        VisionTriageProperties p3 = new VisionTriageProperties();
        p3.setEnabled(true);
        p3.setGoogleApiKey("dummy-key");
        p3.setLocalServiceUrl("http://localhost:8001");
        SmartVisionOrchestrator o3 = new SmartVisionOrchestrator(p3, new GeminiGeneralVisionService(p3, new ImagePrivacyPreprocessor(), mockHttp), new DeterministicTriageEngine(), mockHttp);
        SmartVisionAnalysisResponse r3 = o3.analyze(createValidJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("API_ERROR", r3.getExternalVisionAnalysis().getStatus());
        assertEquals("CONFIRMED_DETECTION", r3.getLocalAiAnalysis().getStatus());
    }
}
