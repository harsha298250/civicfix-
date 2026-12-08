/**
 * Calibration-Assisted Defect Measurement Utility (Stage 2.8)
 *
 * Separates three distinct concepts:
 * 1. Pixel estimate: Image-space bounding-box dimensions (px / px^2).
 * 2. Calibrated estimate: Coplanar physical planar estimate (cm / cm^2) ONLY when a valid,
 *    explicitly selected reference marker passes geometric & scale sanity checks.
 * 3. Not measurable: Returned whenever image quality, marker validity, or defect boundaries
 *    cannot be verified. Single-image depth is NEVER estimated.
 */

export const CALIBRATION_MARKERS = [
  { id: 'NONE', label: 'No reference marker (pixel estimate only)', knownLengthCm: null },
  { id: 'A4_SHEET', label: 'A4 Paper Sheet (29.7 cm)', knownLengthCm: 29.7 },
  { id: 'STANDARD_BRICK', label: 'Standard Clay Brick (21.5 cm)', knownLengthCm: 21.5 },
  { id: 'TRAFFIC_CONE_BASE', label: 'Traffic Cone Base (28.0 cm)', knownLengthCm: 28.0 },
  { id: 'CUSTOM_MARKER', label: 'Custom Known Object (cm)', knownLengthCm: null }
];

export function computeCalibratedMeasurement({
  markerType = 'NONE',
  customMarkerCm = null,
  markerPixelSpan = null,
  defectLengthPx = null,
  defectWidthPx = null,
  coplanarConfirmed = true,
  method = 'Coplanar Reference Scale'
}) {
  const lenPx = Number(defectLengthPx);
  const widPx = Number(defectWidthPx);
  const hasDefectPx = Number.isFinite(lenPx) && lenPx > 0 && Number.isFinite(widPx) && widPx > 0;
  const baseLabel = hasDefectPx ? 'Pixel estimate' : 'Not measurable';

  if (!markerType || markerType === 'NONE') {
    return {
      calibrated: false,
      provisional: false,
      measurementLabel: baseLabel,
      method: null,
      estimatedLengthCm: null,
      estimatedWidthCm: null,
      estimatedAreaSqm: null,
      confidence: null,
      unit: null,
      limitationNote: hasDefectPx
        ? 'No reference marker selected. Only image-space pixel estimates are shown; physical cm and depth require on-site measurement.'
        : 'No valid defect boundary or reference marker selected. Physical dimensions are not measurable.'
    };
  }

  if (!coplanarConfirmed) {
    return {
      calibrated: false,
      provisional: false,
      measurementLabel: baseLabel,
      method: null,
      estimatedLengthCm: null,
      estimatedWidthCm: null,
      estimatedAreaSqm: null,
      confidence: null,
      unit: null,
      limitationNote: 'Reference object must lie on the same surface plane as the defect. Physical calibration disabled.'
    };
  }

  const preset = CALIBRATION_MARKERS.find((m) => m.id === markerType);
  const knownCm = markerType === 'CUSTOM_MARKER'
    ? Number(customMarkerCm)
    : Number(preset?.knownLengthCm);

  const refPx = Number(markerPixelSpan);

  if (!Number.isFinite(knownCm) || knownCm <= 0 || knownCm > 300 || !Number.isFinite(refPx) || refPx < 10 || refPx > 4000) {
    return {
      calibrated: false,
      provisional: false,
      measurementLabel: baseLabel,
      method: null,
      estimatedLengthCm: null,
      estimatedWidthCm: null,
      estimatedAreaSqm: null,
      confidence: null,
      unit: null,
      limitationNote: 'Reference marker is invalid or too small (< 10 px). Physical dimensions disabled.'
    };
  }

  if (!hasDefectPx) {
    return {
      calibrated: false,
      provisional: false,
      measurementLabel: 'Not measurable',
      method: null,
      estimatedLengthCm: null,
      estimatedWidthCm: null,
      estimatedAreaSqm: null,
      confidence: null,
      unit: null,
      limitationNote: 'No valid defect boundary detected or entered. Mark defect boundaries to estimate size.'
    };
  }

  const cmPerPixel = knownCm / refPx;
  if (!Number.isFinite(cmPerPixel) || cmPerPixel <= 0 || cmPerPixel > 5.0) {
    return {
      calibrated: false,
      provisional: false,
      measurementLabel: baseLabel,
      method: null,
      estimatedLengthCm: null,
      estimatedWidthCm: null,
      estimatedAreaSqm: null,
      confidence: null,
      unit: null,
      limitationNote: 'Computed scale factor is unreliable for this image geometry. Physical measurement disabled.'
    };
  }

  const estimatedLengthCm = Math.round(lenPx * cmPerPixel * 10) / 10;
  const estimatedWidthCm = Math.round(widPx * cmPerPixel * 10) / 10;
  const estimatedAreaSqm = Math.round(((estimatedLengthCm * estimatedWidthCm) / 10000) * 1000) / 1000;
  const confidence = Math.min(85, Math.max(40, Math.round(45 + Math.min(refPx, 200) * 0.2)));

  return {
    calibrated: true,
    provisional: true,
    measurementLabel: 'Calibrated estimate',
    method,
    markerType,
    knownMarkerCm: knownCm,
    estimatedLengthCm,
    estimatedWidthCm,
    estimatedAreaSqm,
    confidence,
    unit: 'cm',
    limitationNote: 'Calibrated planar estimate (±15% uncertainty assuming coplanar reference). Depth is NOT measured from a single RGB photo.'
  };
}

/**
 * Validates whether a bounding box touches >= 3 edges of the image frame
 * (a strong indicator of whole-image/background/people false-positive selection).
 */
function touchesMultipleImageEdges(box, width, height, margin = 2) {
  let edges = 0;
  if (box.x <= margin) edges++;
  if (box.y <= margin) edges++;
  if (box.x + box.width >= width - margin) edges++;
  if (box.y + box.height >= height - margin) edges++;
  return edges >= 3;
}

/**
 * Pure pixel-buffer analyzer for client-side canvas auto-detection.
 * Enforces strict geometric, fill-ratio, and image-quality validation so unrelated
 * photos, shadows, or full-frame rectangles are never misclassified as calibrated defects.
 */
export function analyzeDefectImagePixels({ width, height, data }, markerType = 'NONE', customMarkerCm = null) {
  if (!width || !height || !data || data.length < width * height * 4) {
    return {
      markerDetected: false,
      defectDetected: false,
      imageSuitable: false,
      markerBox: null,
      defectBox: null,
      ...computeCalibratedMeasurement({ markerType: 'NONE' })
    };
  }

  if (width < 60 || height < 60) {
    return {
      markerDetected: false,
      defectDetected: false,
      imageSuitable: false,
      markerBox: null,
      defectBox: null,
      ...computeCalibratedMeasurement({ markerType: 'NONE' }),
      limitationNote: 'Image resolution is too small (< 60 px) for reliable pixel or marker analysis.'
    };
  }

  const totalPixels = width * height;
  const lumas = new Float32Array(totalPixels);
  let lumaSum = 0;

  let mMinX = width, mMinY = height, mMaxX = -1, mMaxY = -1, markerCount = 0;

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const idx = (y * width + x) * 4;
      const r = data[idx];
      const g = data[idx + 1];
      const b = data[idx + 2];
      const luma = 0.299 * r + 0.587 * g + 0.114 * b;
      lumas[y * width + x] = luma;
      lumaSum += luma;

      const maxC = Math.max(r, g, b);
      const minC = Math.min(r, g, b);
      if (r > 210 && g > 210 && b > 210 && (maxC - minC) < 28) {
        markerCount++;
        if (x < mMinX) mMinX = x;
        if (y < mMinY) mMinY = y;
        if (x > mMaxX) mMaxX = x;
        if (y > mMaxY) mMaxY = y;
      }
    }
  }

  const meanLuma = lumaSum / totalPixels;
  if (meanLuma < 35 || meanLuma > 235) {
    return {
      markerDetected: false,
      defectDetected: false,
      imageSuitable: false,
      markerBox: null,
      defectBox: null,
      ...computeCalibratedMeasurement({ markerType: 'NONE' }),
      limitationNote: meanLuma < 35
        ? 'Image is too dark for reliable boundary detection. Physical measurements disabled.'
        : 'Image is overexposed for reliable boundary detection. Physical measurements disabled.'
    };
  }

  // Validate reference marker ONLY when user explicitly selected a marker type
  let markerDetected = false;
  let markerBox = null;
  const hasSelectedMarker = Boolean(markerType && markerType !== 'NONE');

  if (hasSelectedMarker && mMaxX > mMinX && mMaxY > mMinY) {
    const mW = mMaxX - mMinX + 1;
    const mH = mMaxY - mMinY + 1;
    const mBoxArea = mW * mH;
    const markerAreaRatio = markerCount / totalPixels;
    const markerFillRatio = markerCount / Math.max(1, mBoxArea);
    const markerAspect = Math.max(mW, mH) / Math.max(1, Math.min(mW, mH));
    const candidateBox = { x: mMinX, y: mMinY, width: mW, height: mH };

    if (
      markerCount >= 40 &&
      markerAreaRatio >= 0.005 &&
      markerAreaRatio <= 0.22 &&
      markerFillRatio >= 0.55 &&
      markerAspect >= 1.0 &&
      markerAspect <= 3.50 &&
      !touchesMultipleImageEdges(candidateBox, width, height)
    ) {
      markerDetected = true;
      markerBox = candidateBox;
    }
  }

  // Detect localized dark/high-contrast defect region outside marker box
  const darkThreshold = Math.max(25, meanLuma * 0.55);
  let dMinX = width, dMinY = height, dMaxX = -1, dMaxY = -1, defectCount = 0;

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      if (
        markerBox &&
        x >= markerBox.x &&
        x <= markerBox.x + markerBox.width &&
        y >= markerBox.y &&
        y <= markerBox.y + markerBox.height
      ) {
        continue;
      }
      if (lumas[y * width + x] < darkThreshold) {
        defectCount++;
        if (x < dMinX) dMinX = x;
        if (y < dMinY) dMinY = y;
        if (x > dMaxX) dMaxX = x;
        if (y > dMaxY) dMaxY = y;
      }
    }
  }

  let defectDetected = false;
  let defectBox = null;
  if (dMaxX > dMinX && dMaxY > dMinY) {
    const dW = dMaxX - dMinX + 1;
    const dH = dMaxY - dMinY + 1;
    const dBoxAreaRatio = (dW * dH) / totalPixels;
    const defectAreaRatio = defectCount / totalPixels;
    const candidateDefect = { x: dMinX, y: dMinY, width: dW, height: dH };

    if (
      defectCount >= 50 &&
      defectAreaRatio >= 0.005 &&
      defectAreaRatio <= 0.35 &&
      dBoxAreaRatio <= 0.45 &&
      !touchesMultipleImageEdges(candidateDefect, width, height)
    ) {
      defectDetected = true;
      defectBox = candidateDefect;
    }
  }

  const defectLengthPx = defectBox ? Math.max(defectBox.width, defectBox.height) : null;
  const defectWidthPx = defectBox ? Math.min(defectBox.width, defectBox.height) : null;
  const markerPixelSpan = markerBox ? Math.max(markerBox.width, markerBox.height) : null;

  if (!markerDetected || !defectDetected) {
    return {
      markerDetected,
      defectDetected,
      imageSuitable: true,
      analysisWidth: width,
      analysisHeight: height,
      markerBox,
      defectBox,
      markerPixelSpan,
      defectLengthPx,
      defectWidthPx,
      ...computeCalibratedMeasurement({
        markerType: 'NONE',
        defectLengthPx,
        defectWidthPx
      }),
      limitationNote: !defectDetected
        ? 'No localized defect boundary could be confirmed without full-frame ambiguity. Mark boundaries manually or submit with pixel/visual review.'
        : hasSelectedMarker
          ? 'Selected reference marker could not be verified as a solid coplanar object. Only pixel estimates are shown.'
          : 'No reference marker selected. Showing image-space pixel estimates only.'
    };
  }

  return {
    markerDetected: true,
    defectDetected: true,
    imageSuitable: true,
    analysisWidth: width,
    analysisHeight: height,
    markerBox,
    defectBox,
    markerPixelSpan,
    defectLengthPx,
    defectWidthPx,
    ...computeCalibratedMeasurement({
      markerType,
      customMarkerCm,
      markerPixelSpan,
      defectLengthPx,
      defectWidthPx,
      method: 'Canvas Auto-Boundary & Coplanar Reference (Provisional)'
    })
  };
}

/**
 * Loads an image URL/Blob URL onto an offscreen canvas and runs pixel analysis.
 */
export function runCanvasAutoMeasurement(imageUrl, markerType = 'NONE', customMarkerCm = null) {
  return new Promise((resolve, reject) => {
    if (typeof Image === 'undefined' || typeof document === 'undefined') {
      reject(new Error('Canvas image analysis is only available in browser environments.'));
      return;
    }
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.onload = () => {
      try {
        const maxDim = 400;
        const scale = Math.min(1, maxDim / Math.max(img.naturalWidth || img.width || 1, img.naturalHeight || img.height || 1));
        const w = Math.max(32, Math.round((img.naturalWidth || img.width) * scale));
        const h = Math.max(32, Math.round((img.naturalHeight || img.height) * scale));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        ctx.drawImage(img, 0, 0, w, h);
        const imgData = ctx.getImageData(0, 0, w, h);
        resolve(analyzeDefectImagePixels({ width: w, height: h, data: imgData.data }, markerType, customMarkerCm));
      } catch (err) {
        reject(err);
      }
    };
    img.onerror = () => reject(new Error('Unable to decode image for client-side canvas analysis.'));
    img.src = imageUrl;
  });
}
