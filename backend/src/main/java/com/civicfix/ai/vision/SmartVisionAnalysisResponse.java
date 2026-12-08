package com.civicfix.ai.vision;

import com.civicfix.ai.dto.AiTriageResult;
import java.util.ArrayList;
import java.util.List;

/**
 * Combined Stage 2.8 Smart Vision response keeping Local YOLO11n,
 * Optional External Gemini Vision, Deterministic Text Triage, and Fusion
 * transparently separated.
 */
public class SmartVisionAnalysisResponse {

    private LocalYoloResult localAiAnalysis = new LocalYoloResult();
    private ExternalVisionResult externalVisionAnalysis = new ExternalVisionResult();
    private AiTriageResult textTriage;
    private FusionResult fusion = new FusionResult();

    public LocalYoloResult getLocalAiAnalysis() { return localAiAnalysis; }
    public void setLocalAiAnalysis(LocalYoloResult localAiAnalysis) { this.localAiAnalysis = localAiAnalysis; }

    public ExternalVisionResult getExternalVisionAnalysis() { return externalVisionAnalysis; }
    public void setExternalVisionAnalysis(ExternalVisionResult externalVisionAnalysis) { this.externalVisionAnalysis = externalVisionAnalysis; }

    public AiTriageResult getTextTriage() { return textTriage; }
    public void setTextTriage(AiTriageResult textTriage) { this.textTriage = textTriage; }

    public FusionResult getFusion() { return fusion; }
    public void setFusion(FusionResult fusion) { this.fusion = fusion; }

    public static class LocalYoloResult {
        private String status = "UNAVAILABLE"; // CONFIRMED_DETECTION, LOW_CONFIDENCE_ONLY, NO_ISSUE_DETECTED, UNSUITABLE_IMAGE, UNAVAILABLE, TIMEOUT
        private String modelId = "Ank0805/waste-pothole-manhole-detection@yolo11n-1.0";
        private String imageQuality = "GOOD";
        private List<String> qualityWarnings = new ArrayList<>();
        private int imageWidth;
        private int imageHeight;
        private int detectionCount;
        private String primaryCategory;
        private Double topConfidence;
        private String severity = "INCONCLUSIVE";
        private String severityExplanation;
        private List<String> recommendedActions = new ArrayList<>();
        private List<YoloDetection> detections = new ArrayList<>();
        private List<YoloDetection> lowConfidenceDetections = new ArrayList<>();
        private String errorMessage;

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getModelId() { return modelId; }
        public void setModelId(String modelId) { this.modelId = modelId; }
        public String getImageQuality() { return imageQuality; }
        public void setImageQuality(String imageQuality) { this.imageQuality = imageQuality; }
        public List<String> getQualityWarnings() { return qualityWarnings; }
        public void setQualityWarnings(List<String> qualityWarnings) { this.qualityWarnings = qualityWarnings; }
        public int getImageWidth() { return imageWidth; }
        public void setImageWidth(int imageWidth) { this.imageWidth = imageWidth; }
        public int getImageHeight() { return imageHeight; }
        public void setImageHeight(int imageHeight) { this.imageHeight = imageHeight; }
        public int getDetectionCount() { return detectionCount; }
        public void setDetectionCount(int detectionCount) { this.detectionCount = detectionCount; }
        public String getPrimaryCategory() { return primaryCategory; }
        public void setPrimaryCategory(String primaryCategory) { this.primaryCategory = primaryCategory; }
        public Double getTopConfidence() { return topConfidence; }
        public void setTopConfidence(Double topConfidence) { this.topConfidence = topConfidence; }
        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public String getSeverityExplanation() { return severityExplanation; }
        public void setSeverityExplanation(String severityExplanation) { this.severityExplanation = severityExplanation; }
        public List<String> getRecommendedActions() { return recommendedActions; }
        public void setRecommendedActions(List<String> recommendedActions) { this.recommendedActions = recommendedActions; }
        public List<YoloDetection> getDetections() { return detections; }
        public void setDetections(List<YoloDetection> detections) { this.detections = detections; }
        public List<YoloDetection> getLowConfidenceDetections() { return lowConfidenceDetections; }
        public void setLowConfidenceDetections(List<YoloDetection> lowConfidenceDetections) { this.lowConfidenceDetections = lowConfidenceDetections; }
        public String getErrorMessage() { return errorMessage; }
        public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    }

    public static class YoloDetection {
        private String detectionId;
        private String category;
        private double confidence;
        private String detectionStatus;
        private String modelId;
        private double xmin;
        private double ymin;
        private double xmax;
        private double ymax;
        private double normXmin;
        private double normYmin;
        private double normXmax;
        private double normYmax;
        private int pixelWidth;
        private int pixelHeight;
        private int pixelArea;
        private double imageAreaPercent;
        private String measurementLabel = "Pixel estimate";
        private boolean calibrated;
        private Double lengthCm;
        private Double widthCm;
        private Double areaCm2;
        private String measurementMessage;

        public String getDetectionId() { return detectionId; }
        public void setDetectionId(String detectionId) { this.detectionId = detectionId; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public double getConfidence() { return confidence; }
        public void setConfidence(double confidence) { this.confidence = confidence; }
        public String getDetectionStatus() { return detectionStatus; }
        public void setDetectionStatus(String detectionStatus) { this.detectionStatus = detectionStatus; }
        public String getModelId() { return modelId; }
        public void setModelId(String modelId) { this.modelId = modelId; }
        public double getXmin() { return xmin; }
        public void setXmin(double xmin) { this.xmin = xmin; }
        public double getYmin() { return ymin; }
        public void setYmin(double ymin) { this.ymin = ymin; }
        public double getXmax() { return xmax; }
        public void setXmax(double xmax) { this.xmax = xmax; }
        public double getYmax() { return ymax; }
        public void setYmax(double ymax) { this.ymax = ymax; }
        public double getNormXmin() { return normXmin; }
        public void setNormXmin(double normXmin) { this.normXmin = normXmin; }
        public double getNormYmin() { return normYmin; }
        public void setNormYmin(double normYmin) { this.normYmin = normYmin; }
        public double getNormXmax() { return normXmax; }
        public void setNormXmax(double normXmax) { this.normXmax = normXmax; }
        public double getNormYmax() { return normYmax; }
        public void setNormYmax(double normYmax) { this.normYmax = normYmax; }
        public int getPixelWidth() { return pixelWidth; }
        public void setPixelWidth(int pixelWidth) { this.pixelWidth = pixelWidth; }
        public int getPixelHeight() { return pixelHeight; }
        public void setPixelHeight(int pixelHeight) { this.pixelHeight = pixelHeight; }
        public int getPixelArea() { return pixelArea; }
        public void setPixelArea(int pixelArea) { this.pixelArea = pixelArea; }
        public double getImageAreaPercent() { return imageAreaPercent; }
        public void setImageAreaPercent(double imageAreaPercent) { this.imageAreaPercent = imageAreaPercent; }
        public String getMeasurementLabel() { return measurementLabel; }
        public void setMeasurementLabel(String measurementLabel) { this.measurementLabel = measurementLabel; }
        public boolean isCalibrated() { return calibrated; }
        public void setCalibrated(boolean calibrated) { this.calibrated = calibrated; }
        public Double getLengthCm() { return lengthCm; }
        public void setLengthCm(Double lengthCm) { this.lengthCm = lengthCm; }
        public Double getWidthCm() { return widthCm; }
        public void setWidthCm(Double widthCm) { this.widthCm = widthCm; }
        public Double getAreaCm2() { return areaCm2; }
        public void setAreaCm2(Double areaCm2) { this.areaCm2 = areaCm2; }
        public String getMeasurementMessage() { return measurementMessage; }
        public void setMeasurementMessage(String measurementMessage) { this.measurementMessage = measurementMessage; }
    }

    public static class ExternalVisionResult {
        private boolean consented;
        private String status = "NOT_REQUESTED_NO_CONSENT";
        private String modelId;
        private String sceneDescription;
        private List<String> visibleObjects = new ArrayList<>();
        private String possibleCivicIssue;
        private String suggestedCategory;
        private List<String> supportingObservations = new ArrayList<>();
        private Double confidence;
        private String uncertaintyNote;
        private String imageQuality;
        private boolean relevantToCivicComplaint = true;
        private boolean humanConfirmationRequired = true;
        private String errorMessage;

        public boolean isConsented() { return consented; }
        public void setConsented(boolean consented) { this.consented = consented; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getModelId() { return modelId; }
        public void setModelId(String modelId) { this.modelId = modelId; }
        public String getSceneDescription() { return sceneDescription; }
        public void setSceneDescription(String sceneDescription) { this.sceneDescription = sceneDescription; }
        public List<String> getVisibleObjects() { return visibleObjects; }
        public void setVisibleObjects(List<String> visibleObjects) { this.visibleObjects = visibleObjects; }
        public String getPossibleCivicIssue() { return possibleCivicIssue; }
        public void setPossibleCivicIssue(String possibleCivicIssue) { this.possibleCivicIssue = possibleCivicIssue; }
        public String getSuggestedCategory() { return suggestedCategory; }
        public void setSuggestedCategory(String suggestedCategory) { this.suggestedCategory = suggestedCategory; }
        public List<String> getSupportingObservations() { return supportingObservations; }
        public void setSupportingObservations(List<String> supportingObservations) { this.supportingObservations = supportingObservations; }
        public Double getConfidence() { return confidence; }
        public void setConfidence(Double confidence) { this.confidence = confidence; }
        public String getUncertaintyNote() { return uncertaintyNote; }
        public void setUncertaintyNote(String uncertaintyNote) { this.uncertaintyNote = uncertaintyNote; }
        public String getImageQuality() { return imageQuality; }
        public void setImageQuality(String imageQuality) { this.imageQuality = imageQuality; }
        public boolean isRelevantToCivicComplaint() { return relevantToCivicComplaint; }
        public void setRelevantToCivicComplaint(boolean relevantToCivicComplaint) { this.relevantToCivicComplaint = relevantToCivicComplaint; }
        public boolean isHumanConfirmationRequired() { return humanConfirmationRequired; }
        public void setHumanConfirmationRequired(boolean humanConfirmationRequired) { this.humanConfirmationRequired = humanConfirmationRequired; }
        public String getErrorMessage() { return errorMessage; }
        public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    }

    public static class FusionResult {
        private String agreementStatus = "PARTIAL_LOCAL_ONLY";
        private String resultState = "UNCERTAIN"; // ISSUE_DETECTED, NO_SUPPORTED_ISSUE_DETECTED, UNCERTAIN, IMAGE_QUALITY_INSUFFICIENT, AI_SERVICE_UNAVAILABLE
        private String suggestedCategory;
        private String suggestedDescription;
        private String measurementAvailability = "Not measurable";
        private String disagreementDetails;
        private String fusionSummary;
        private boolean citizenConfirmationRequired = true;
        private boolean submissionAllowed = true;

        public String getAgreementStatus() { return agreementStatus; }
        public void setAgreementStatus(String agreementStatus) { this.agreementStatus = agreementStatus; }
        public String getResultState() { return resultState; }
        public void setResultState(String resultState) { this.resultState = resultState; }
        public String getSuggestedCategory() { return suggestedCategory; }
        public void setSuggestedCategory(String suggestedCategory) { this.suggestedCategory = suggestedCategory; }
        public String getSuggestedDescription() { return suggestedDescription; }
        public void setSuggestedDescription(String suggestedDescription) { this.suggestedDescription = suggestedDescription; }
        public String getMeasurementAvailability() { return measurementAvailability; }
        public void setMeasurementAvailability(String measurementAvailability) { this.measurementAvailability = measurementAvailability; }
        public String getDisagreementDetails() { return disagreementDetails; }
        public void setDisagreementDetails(String disagreementDetails) { this.disagreementDetails = disagreementDetails; }
        public String getFusionSummary() { return fusionSummary; }
        public void setFusionSummary(String fusionSummary) { this.fusionSummary = fusionSummary; }
        public boolean isCitizenConfirmationRequired() { return citizenConfirmationRequired; }
        public void setCitizenConfirmationRequired(boolean citizenConfirmationRequired) { this.citizenConfirmationRequired = citizenConfirmationRequired; }
        public boolean isSubmissionAllowed() { return submissionAllowed; }
        public void setSubmissionAllowed(boolean submissionAllowed) { this.submissionAllowed = submissionAllowed; }
    }
}
