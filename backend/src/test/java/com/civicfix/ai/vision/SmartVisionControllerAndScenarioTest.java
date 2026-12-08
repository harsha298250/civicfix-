package com.civicfix.ai.vision;

import com.civicfix.ai.triage.DeterministicTriageEngine;
import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.RateLimitExceededException;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.security.ratelimit.RateLimitInterceptor;
import com.civicfix.security.ratelimit.RateLimitProperties;
import com.civicfix.security.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SmartVisionControllerAndScenarioTest {

    private byte[] createJpeg() throws Exception {
        BufferedImage img = new BufferedImage(160, 160, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    @SuppressWarnings("unchecked")
    @Test
    void requestLevelExternalConsentFalseNeverCallsGemini() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("test-key");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "open_manhole",
                  "top_confidence": 0.92,
                  "detections": [{
                    "detection_id": "d-mh",
                    "category": "open_manhole",
                    "confidence": 0.92,
                    "detection_status": "CONFIRMED",
                    "model_id": "Ank0805/waste-pothole-manhole-detection@yolo11n-1.0",
                    "bounding_box": {"xmin": 20, "ymin": 20, "xmax": 120, "ymax": 120},
                    "normalized_box": {"xmin": 0.12, "ymin": 0.12, "xmax": 0.75, "ymax": 0.75},
                    "pixel_width": 100,
                    "pixel_height": 100,
                    "pixel_area": 10000,
                    "image_area_percent": 39.0,
                    "physical_measurement": {"calibrated": false, "measurement_label": "Pixel estimate", "message": "Uncalibrated"}
                  }],
                  "low_confidence_detections": []
                }
                """);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(yoloResp);

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new SmartVisionController(orchestrator)).build();

        MockMultipartFile file = new MockMultipartFile("file", "manhole.jpg", "image/jpeg", createJpeg());
        mockMvc.perform(multipart("/api/ai/vision/analyze")
                        .file(file)
                        .param("externalConsent", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.localAiAnalysis.primaryCategory").value("open_manhole"))
                .andExpect(jsonPath("$.data.externalVisionAnalysis.status").value("NOT_REQUESTED_NO_CONSENT"))
                .andExpect(jsonPath("$.data.fusion.suggestedCategory").value("DRAINAGE"))
                .andExpect(jsonPath("$.data.fusion.measurementAvailability").value("Pixel estimate"));

        verify(mockHttp, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void malformedGeminiResponseFallsBackCleanlyKeepingLocalYolo() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("test-key");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloResp = Mockito.mock(HttpResponse.class);
        when(yoloResp.statusCode()).thenReturn(200);
        when(yoloResp.body()).thenReturn("""
                {
                  "analysis_status": "CONFIRMED_DETECTION",
                  "detection_count": 1,
                  "primary_category": "pothole",
                  "top_confidence": 0.87,
                  "detections": [],
                  "low_confidence_detections": []
                }
                """);
        HttpResponse<String> badGeminiResp = Mockito.mock(HttpResponse.class);
        when(badGeminiResp.statusCode()).thenReturn(200);
        when(badGeminiResp.body()).thenReturn("""
                {"candidates":[{"content":{"parts":[{"text":"{not-valid-json"}]}}]}
                """);

        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(yoloResp)
                .thenReturn(badGeminiResp);

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new SmartVisionController(orchestrator)).build();

        MockMultipartFile file = new MockMultipartFile("file", "pothole.jpg", "image/jpeg", createJpeg());
        mockMvc.perform(multipart("/api/ai/vision/analyze")
                        .file(file)
                        .param("externalConsent", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.externalVisionAnalysis.status").value("INVALID_RESPONSE"))
                .andExpect(jsonPath("$.data.fusion.agreementStatus").value("PARTIAL_LOCAL_ONLY"))
                .andExpect(jsonPath("$.data.fusion.suggestedCategory").value("ROADS"));
    }

    @SuppressWarnings("unchecked")
    @Test
    void complementaryNonYoloAndUnrelatedGroupPhotoScenariosHandledHonesty() throws Exception {
        VisionTriageProperties props = new VisionTriageProperties();
        props.setEnabled(true);
        props.setGoogleApiKey("test-key");
        props.setLocalServiceUrl("http://localhost:8001");

        HttpClient mockHttp = Mockito.mock(HttpClient.class);
        HttpResponse<String> yoloNone = Mockito.mock(HttpResponse.class);
        when(yoloNone.statusCode()).thenReturn(200);
        when(yoloNone.body()).thenReturn("""
                {"analysis_status": "NO_ISSUE_DETECTED", "detection_count": 0, "detections": [], "low_confidence_detections": []}
                """);

        HttpResponse<String> geminiStreetlight = Mockito.mock(HttpResponse.class);
        when(geminiStreetlight.statusCode()).thenReturn(200);
        when(geminiStreetlight.body()).thenReturn("""
                {"candidates":[{"content":{"parts":[{"text":"{\\"sceneDescription\\":\\"Bent streetlamp pole at intersection\\",\\"visibleObjects\\":[\\"streetlight\\"],\\"possibleCivicIssue\\":\\"Damaged streetlight\\",\\"suggestedCategory\\":\\"STREET_LIGHT\\",\\"supportingObservations\\":[\\"Tilted lamp post\\"],\\"confidence\\":0.85,\\"uncertaintyNote\\":\\"Confirm pole ID\\",\\"imageQuality\\":\\"GOOD\\",\\"relevantToCivicComplaint\\":true,\\"humanConfirmationRequired\\":true}"}]}}]}
                """);

        HttpResponse<String> geminiFootpath = Mockito.mock(HttpResponse.class);
        when(geminiFootpath.statusCode()).thenReturn(200);
        when(geminiFootpath.body()).thenReturn("""
                {"candidates":[{"content":{"parts":[{"text":"{\\"sceneDescription\\":\\"Cracked concrete sidewalk tiles\\",\\"visibleObjects\\":[\\"footpath\\"],\\"possibleCivicIssue\\":\\"Broken footpath\\",\\"suggestedCategory\\":\\"ROADS\\",\\"supportingObservations\\":[\\"Uneven slabs\\"],\\"confidence\\":0.81,\\"uncertaintyNote\\":\\"Confirm location\\",\\"imageQuality\\":\\"GOOD\\",\\"relevantToCivicComplaint\\":true,\\"humanConfirmationRequired\\":true}"}]}}]}
                """);

        HttpResponse<String> geminiGroupPhoto = Mockito.mock(HttpResponse.class);
        when(geminiGroupPhoto.statusCode()).thenReturn(200);
        when(geminiGroupPhoto.body()).thenReturn("""
                {"candidates":[{"content":{"parts":[{"text":"{\\"sceneDescription\\":\\"Group of people standing indoors\\",\\"visibleObjects\\":[\\"people\\"],\\"possibleCivicIssue\\":\\"Unrelated photograph\\",\\"suggestedCategory\\":\\"NONE\\",\\"supportingObservations\\":[\\"No civic defect\\"],\\"confidence\\":0.94,\\"uncertaintyNote\\":\\"Unrelated photo\\",\\"imageQuality\\":\\"GOOD\\",\\"relevantToCivicComplaint\\":false,\\"humanConfirmationRequired\\":true}"}]}}]}
                """);

        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(yoloNone).thenReturn(geminiStreetlight)
                .thenReturn(yoloNone).thenReturn(geminiFootpath)
                .thenReturn(yoloNone).thenReturn(geminiGroupPhoto);

        GeminiGeneralVisionService gemini = new GeminiGeneralVisionService(props, new ImagePrivacyPreprocessor(), mockHttp);
        SmartVisionOrchestrator orchestrator = new SmartVisionOrchestrator(props, gemini, new DeterministicTriageEngine(), mockHttp);

        SmartVisionAnalysisResponse rLight = orchestrator.analyze(createJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("COMPLEMENTARY_GENERAL_VISION", rLight.getFusion().getAgreementStatus());
        assertEquals("STREET_LIGHT", rLight.getFusion().getSuggestedCategory());
        assertEquals("Not measurable", rLight.getFusion().getMeasurementAvailability());

        SmartVisionAnalysisResponse rFootpath = orchestrator.analyze(createJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("COMPLEMENTARY_GENERAL_VISION", rFootpath.getFusion().getAgreementStatus());
        assertEquals("ROADS", rFootpath.getFusion().getSuggestedCategory());

        SmartVisionAnalysisResponse rGroup = orchestrator.analyze(createJpeg(), "image/jpeg", true, "", "", null, null);
        assertEquals("NO_ISSUE_DETECTED", rGroup.getFusion().getAgreementStatus());
        assertNull(rGroup.getFusion().getSuggestedCategory());
        assertEquals("Not measurable", rGroup.getFusion().getMeasurementAvailability());
    }

    @Test
    void uploadSizeUnsupportedFormatAndRateLimitEnforced() {
        SmartVisionController controller = new SmartVisionController(Mockito.mock(SmartVisionOrchestrator.class));

        MockMultipartFile oversized = new MockMultipartFile("file", "huge.jpg", "image/jpeg", new byte[(10 * 1024 * 1024) + 10]);
        assertThrows(BadRequestException.class, () ->
                controller.analyzePhoto(oversized, false, null, null, null, null));

        MockMultipartFile gif = new MockMultipartFile("file", "anim.gif", "image/gif", new byte[]{1, 2, 3});
        assertThrows(BadRequestException.class, () ->
                controller.analyzePhoto(gif, false, null, null, null, null));

        RateLimitProperties rlProps = new RateLimitProperties();
        rlProps.getUpload().setCapacity(1);
        RateLimitInterceptor interceptor = new RateLimitInterceptor(
                new RateLimiterService(), rlProps, new ClientIpResolver(false));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/ai/vision/analyze");
        req.setRemoteAddr("127.0.0.1");
        assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
        assertThrows(RateLimitExceededException.class, () ->
                interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
    }
}
