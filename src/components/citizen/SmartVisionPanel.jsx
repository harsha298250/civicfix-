import React from 'react';
import { useTranslation } from '../../context/LanguageContext';

/**
 * CivicFix Smart Vision Analysis Card (Stage 2.8)
 *
 * Explicitly separates:
 * 1. Local CivicFix AI (YOLO11n hosted on CivicFix server)
 * 2. Optional External Google Gemini Vision (only when explicit consent checkbox is checked)
 *
 * Never auto-submits complaints and never blocks manual submission when AI fails or disagrees.
 */
const SmartVisionPanel = ({
  photoPreviewUrl,
  photoName,
  visionEnabled,
  visionProviderName,
  externalConsent,
  onToggleExternalConsent,
  analyzing,
  analysisResult,
  analysisError,
  onRunAnalysis,
  onConfirmSuggestion,
  onChangeCategory,
  onEditDescription,
  onRemovePhoto
}) => {
  const { t } = useTranslation();

  if (!photoPreviewUrl) {
    return null;
  }

  const local = analysisResult?.localAiAnalysis;
  const external = analysisResult?.externalVisionAnalysis;
  const fusion = analysisResult?.fusion;
  const detections = Array.isArray(local?.detections) ? local.detections : [];
  const lowConfDetections = Array.isArray(local?.lowConfidenceDetections) ? local.lowConfidenceDetections : [];
  const qualityWarnings = Array.isArray(local?.qualityWarnings) ? local.qualityWarnings : [];

  const isDisagreement = fusion?.agreementStatus === 'DISAGREEMENT';
  const isNoIssue = fusion?.agreementStatus === 'NO_ISSUE_DETECTED';
  const isUnsuitable = fusion?.agreementStatus === 'UNSUITABLE_IMAGE';

  return (
    <div
      className="p-4 rounded-xl bg-surface-container-low border border-outline-variant/40 space-y-4"
      data-testid="smart-vision-panel"
    >
      {/* Header */}
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 className="text-sm font-bold text-primary">
            {t('reportComplaint.smartVisionTitle') || 'CivicFix Smart Vision Analysis'}
          </h3>
          <p className="text-xs text-on-surface-variant">
            {t('reportComplaint.smartVisionSubtitle') || 'Preliminary visual check to help you categorize your report. You always confirm or edit before submitting.'}
          </p>
        </div>
        <button
          type="button"
          onClick={onRemovePhoto}
          className="px-2.5 py-1.5 rounded-lg text-xs font-semibold text-error border border-error/30 hover:bg-error/10 transition-colors"
          data-testid="smart-vision-remove-photo"
        >
          {t('reportComplaint.smartVisionRemovePhoto') || 'Remove photograph'}
        </button>
      </div>

      {/* Image Preview + Detected Region Overlay */}
      <div className="relative w-full max-w-md mx-auto rounded-lg overflow-hidden border border-outline-variant/40 bg-black/5">
        <img
          src={photoPreviewUrl}
          alt={photoName || 'Uploaded civic evidence preview'}
          className="w-full max-h-64 object-contain block mx-auto"
        />
        {detections.length > 0 && (
          <svg
            viewBox="0 0 1 1"
            preserveAspectRatio="none"
            className="absolute inset-0 w-full h-full pointer-events-none"
            aria-label="Detected defect region overlay"
          >
            {detections.map((det, idx) => {
              const x = Number(det.normXmin || 0);
              const y = Number(det.normYmin || 0);
              const w = Math.max(0.01, Number(det.normXmax || 0) - x);
              const h = Math.max(0.01, Number(det.normYmax || 0) - y);
              return (
                <g key={det.detectionId || idx}>
                  <rect
                    x={x}
                    y={y}
                    width={w}
                    height={h}
                    fill="rgba(220, 38, 38, 0.14)"
                    stroke="#DC2626"
                    strokeWidth="0.008"
                  />
                </g>
              );
            })}
          </svg>
        )}
      </div>

      {/* Explicit Local AI vs Optional External AI Privacy & Consent Controls */}
      <div className="space-y-2.5">
        <div className="p-3 rounded-lg bg-surface-container border border-outline-variant/30 text-xs text-on-surface-variant">
          <span className="font-bold text-on-surface block mb-0.5">
            {t('reportComplaint.localAiNoticeTitle') || 'Local CivicFix AI Analysis (YOLO11n)'}
          </span>
          {t('reportComplaint.localAiNoticeDesc') ||
            'When you run analysis, this photograph is sent to the CivicFix-hosted AI inference service to check for potholes, open manholes, and waste piles. EXIF location metadata is stripped.'}
        </div>

        <label className="flex items-start gap-2.5 p-3 rounded-lg bg-surface-container border border-outline-variant/30 cursor-pointer">
          <input
            type="checkbox"
            data-testid="vision-consent-checkbox"
            checked={Boolean(externalConsent)}
            onChange={(e) => onToggleExternalConsent(e.target.checked)}
            className="mt-0.5 w-4 h-4 rounded border-outline-variant text-secondary focus:ring-secondary shrink-0"
          />
          <span className="text-xs text-on-surface-variant leading-relaxed">
            <strong className="text-on-surface">
              {t('reportComplaint.externalAiConsentTitle', { provider: visionProviderName || 'Google Gemini' }) ||
                `Optional External AI Analysis (${visionProviderName || 'Google Gemini'})`}
            </strong>
            <br />
            {t('reportComplaint.externalAiConsentDesc') ||
              'Send a sanitized copy of this photograph to Google Gemini for broader scene description and non-road civic issue detection. Optional and separate from complaint submission.'}
            {!visionEnabled && (
              <span className="block mt-1 text-[11px] text-amber-700 dark:text-amber-300">
                External Gemini vision is currently disabled on the server; local CivicFix AI and manual reporting still work normally.
              </span>
            )}
          </span>
        </label>
      </div>

      {/* Action Button */}
      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          onClick={onRunAnalysis}
          disabled={analyzing}
          data-testid="smart-vision-run-btn"
          className="px-4 py-2 rounded-lg bg-primary text-on-primary text-xs font-bold hover:opacity-95 disabled:opacity-60 transition-opacity"
        >
          {analyzing
            ? (t('reportComplaint.smartVisionAnalyzing') || 'Analyzing photograph...')
            : analysisResult
              ? (t('reportComplaint.smartVisionRetry') || 'Retry analysis')
              : (t('reportComplaint.smartVisionRun') || 'Run Smart Vision Analysis')}
        </button>
      </div>

      {/* Error / Fallback Banner */}
      {analysisError && (
        <div
          className="p-3 rounded-lg bg-amber-50 dark:bg-amber-950/30 border border-amber-300/60 text-xs text-amber-900 dark:text-amber-200"
          role="alert"
        >
          {analysisError} You can still choose a category and submit your complaint manually.
        </div>
      )}

      {/* Results Card */}
      {analysisResult && (
        <div
          className="p-3.5 rounded-xl bg-surface-container-lowest border border-outline-variant/40 space-y-3"
          data-testid="smart-vision-results"
        >
          {/* Honest Top-Level Status Badge */}
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span
              data-testid="smart-vision-status-label"
              className={`px-2.5 py-1 rounded-full text-[11px] font-bold ${
                fusion?.agreementStatus === 'AI_UNAVAILABLE'
                  ? 'bg-red-50 text-red-700 border border-red-200'
                  : isUnsuitable
                    ? 'bg-amber-50 text-amber-800 border border-amber-300'
                    : isDisagreement || local?.status === 'LOW_CONFIDENCE_ONLY'
                      ? 'bg-amber-50 text-amber-800 border border-amber-300'
                      : isNoIssue
                        ? 'bg-surface-container text-on-surface-variant border border-outline-variant/40'
                        : 'bg-emerald-50 text-emerald-700 border border-emerald-200'
              }`}
            >
              {fusion?.resultState === 'AI_SERVICE_UNAVAILABLE' || fusion?.agreementStatus === 'AI_UNAVAILABLE'
                ? 'AI service unavailable.'
                : fusion?.resultState === 'IMAGE_QUALITY_INSUFFICIENT' || isUnsuitable
                  ? 'Image quality insufficient.'
                  : fusion?.resultState === 'UNCERTAIN' || isDisagreement || local?.status === 'LOW_CONFIDENCE_ONLY'
                    ? 'Unable to determine reliably.'
                    : fusion?.resultState === 'NO_SUPPORTED_ISSUE_DETECTED' || isNoIssue
                      ? 'No supported issue detected.'
                      : 'Issue detected.'}
            </span>
          </div>
          {/* Quality Warnings */}
          {qualityWarnings.length > 0 && (
            <div className="p-2.5 rounded-lg bg-amber-50 dark:bg-amber-950/30 border border-amber-300/60 text-xs text-amber-900 dark:text-amber-200 space-y-1">
              <strong className="block">Image quality warning ({local?.imageQuality}):</strong>
              {qualityWarnings.map((w, idx) => (
                <div key={idx}>• {w}</div>
              ))}
            </div>
          )}

          {/* Disagreement / No Issue Banner */}
          {isDisagreement && fusion?.disagreementDetails && (
            <div
              className="p-2.5 rounded-lg bg-amber-50 dark:bg-amber-950/30 border border-amber-400/70 text-xs text-amber-900 dark:text-amber-100"
              data-testid="smart-vision-disagreement"
            >
              <strong className="block mb-0.5">Models disagree — your confirmation is required</strong>
              {fusion.disagreementDetails}
            </div>
          )}

          {(isNoIssue || isUnsuitable) && (
            <div className="p-2.5 rounded-lg bg-surface-container border border-outline-variant/40 text-xs text-on-surface-variant">
              {fusion?.fusionSummary}
            </div>
          )}

          {/* Structured Summary Grid */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-xs">
            <div className="p-2.5 rounded-lg bg-surface-container/60">
              <span className="text-[10px] uppercase tracking-wider text-on-surface-variant block">
                What the image appears to show
              </span>
              <span className="font-medium text-on-surface">
                {external?.status === 'COMPLETED' && external?.sceneDescription
                  ? external.sceneDescription
                  : fusion?.fusionSummary || 'Local defect scan completed.'}
              </span>
            </div>

            <div className="p-2.5 rounded-lg bg-surface-container/60">
              <span className="text-[10px] uppercase tracking-wider text-on-surface-variant block">
                Suggested category & status
              </span>
              <span className="font-bold text-primary">
                {fusion?.suggestedCategory || 'Manual selection required'}
              </span>
              <span className="block text-[11px] text-on-surface-variant mt-0.5">
                {local?.status === 'CONFIRMED_DETECTION'
                  ? `Local YOLO11n: ${local.primaryCategory} (${Math.round((local.topConfidence || 0) * 100)}%)`
                  : local?.status === 'LOW_CONFIDENCE_ONLY'
                    ? `Local YOLO11n: Low-confidence only (${lowConfDetections.length})`
                    : `Local YOLO11n: ${local?.status || 'UNAVAILABLE'}`}
                {external?.status === 'COMPLETED'
                  ? ` • Gemini: ${external.possibleCivicIssue}`
                  : external?.status === 'DISABLED_ON_SERVER'
                    ? ' • Gemini: Disabled on server'
                    : external?.status === 'MISSING_CREDENTIALS'
                      ? ' • Gemini: Credentials not configured'
                      : external?.status === 'API_ERROR'
                        ? ' • Gemini: Provider API error'
                        : external?.status === 'TIMEOUT'
                          ? ' • Gemini: Request timed out'
                          : external?.status === 'INVALID_RESPONSE'
                            ? ' • Gemini: Invalid response'
                            : ` • Gemini: ${external?.status || 'NOT_REQUESTED'}`}
              </span>
              {external?.errorMessage && external?.status !== 'NOT_REQUESTED_NO_CONSENT' && (
                <span className="block text-[11px] text-amber-700 dark:text-amber-300 mt-0.5">
                  {external.errorMessage}
                </span>
              )}
            </div>

            <div className="p-2.5 rounded-lg bg-surface-container/60">
              <span className="text-[10px] uppercase tracking-wider text-on-surface-variant block">
                Measurement availability
              </span>
              <span className="font-semibold text-on-surface">
                {fusion?.measurementAvailability || 'Not measurable'}
              </span>
              {detections[0] && (
                <span className="block text-[11px] text-on-surface-variant mt-0.5">
                  {detections[0].pixelWidth}×{detections[0].pixelHeight} px ({detections[0].imageAreaPercent}% of frame)
                </span>
              )}
            </div>

            <div className="p-2.5 rounded-lg bg-surface-container/60">
              <span className="text-[10px] uppercase tracking-wider text-on-surface-variant block">
                Suggested description
              </span>
              <span className="text-on-surface">
                {fusion?.suggestedDescription || 'Describe the visible issue in your own words.'}
              </span>
            </div>
          </div>

          {/* Citizen Decision Controls */}
          <div className="flex flex-wrap gap-2 pt-1">
            {fusion?.suggestedCategory && (
              <button
                type="button"
                onClick={() => onConfirmSuggestion(fusion.suggestedCategory, fusion.suggestedDescription)}
                data-testid="smart-vision-confirm-btn"
                className="px-3 py-1.5 rounded-lg bg-secondary text-white text-xs font-bold hover:opacity-95"
              >
                Confirm suggestion
              </button>
            )}
            <button
              type="button"
              onClick={onChangeCategory}
              className="px-3 py-1.5 rounded-lg border border-outline-variant text-xs font-semibold text-on-surface hover:bg-surface-container"
            >
              Change category
            </button>
            <button
              type="button"
              onClick={() => onEditDescription(fusion?.suggestedDescription || '')}
              className="px-3 py-1.5 rounded-lg border border-outline-variant text-xs font-semibold text-on-surface hover:bg-surface-container"
            >
              Edit description
            </button>
          </div>
        </div>
      )}
    </div>
  );
};

export default SmartVisionPanel;
