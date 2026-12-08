import os
import tempfile
import uuid
from datetime import datetime, timezone
from typing import Optional

from .config import (
    CONFIDENCE_THRESHOLD,
    MODEL_NAME,
    MODEL_VERSION,
    SUPPORTED_CLASSES,
    UNSUPPORTED_CLASSES,
)
from .image_processing import render_annotated_image_base64, validate_and_sanitize_image
from .measurement import compute_pixel_and_physical_measurements
from .model_loader import get_model
from .recommendations import get_recommendations
from .schemas import AnalyzeResponse, BoundingBox, DetectionItem
from .severity import assess_severity


def run_analysis(
    raw_bytes: bytes,
    pixels_per_cm: Optional[float] = None,
    calibration_method: Optional[str] = None,
) -> AnalyzeResponse:
    clean_img, img_w, img_h = validate_and_sanitize_image(raw_bytes)
    model = get_model()

    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(suffix=".jpg", delete=False) as tmp:
            tmp_path = tmp.name
            clean_img.save(tmp_path, format="JPEG", quality=92)

        results = model.predict(source=tmp_path, conf=CONFIDENCE_THRESHOLD, verbose=False)
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass

    detections_raw = []
    if results and len(results) > 0 and results[0].boxes is not None:
        boxes = results[0].boxes
        names = results[0].names or model.names
        for i in range(len(boxes)):
            xyxy = boxes.xyxy[i].tolist()
            conf = float(boxes.conf[i].item())
            cls_idx = int(boxes.cls[i].item())
            label = str(names.get(cls_idx, f"class_{cls_idx}"))
            xmin, ymin, xmax, ymax = [round(float(v), 2) for v in xyxy]
            meas = compute_pixel_and_physical_measurements(
                xmin=xmin,
                ymin=ymin,
                xmax=xmax,
                ymax=ymax,
                img_width=img_w,
                img_height=img_h,
                pixels_per_cm=pixels_per_cm,
                calibration_method=calibration_method,
            )
            detections_raw.append({
                "detection_id": f"det-{uuid.uuid4().hex[:8]}",
                "category": label,
                "confidence": round(conf, 4),
                "bounding_box": {"xmin": xmin, "ymin": ymin, "xmax": xmax, "ymax": ymax},
                **meas,
            })

    detections_raw.sort(key=lambda d: d["confidence"], reverse=True)
    primary_category = detections_raw[0]["category"] if detections_raw else None
    top_confidence = detections_raw[0]["confidence"] if detections_raw else None

    severity, severity_explanation = assess_severity(detections_raw)
    recommended_actions = get_recommendations(primary_category)
    annotated_b64 = render_annotated_image_base64(clean_img, detections_raw)

    detection_models = [
        DetectionItem(
            detection_id=d["detection_id"],
            category=d["category"],
            confidence=d["confidence"],
            bounding_box=BoundingBox(**d["bounding_box"]),
            pixel_width=d["pixel_width"],
            pixel_height=d["pixel_height"],
            pixel_area=d["pixel_area"],
            image_area_percent=d["image_area_percent"],
            measurement_type=d["measurement_type"],
            segmentation_area=d["segmentation_area"],
            physical_measurement=d["physical_measurement"],
        )
        for d in detections_raw
    ]

    return AnalyzeResponse(
        model_name=MODEL_NAME,
        model_version=MODEL_VERSION,
        analysis_timestamp=datetime.now(timezone.utc).isoformat(),
        image_width=img_w,
        image_height=img_h,
        detection_count=len(detection_models),
        primary_category=primary_category,
        top_confidence=top_confidence,
        severity=severity,
        severity_explanation=severity_explanation,
        recommended_actions=recommended_actions,
        detections=detection_models,
        unsupported_categories_note=(
            f"Supported classes: {', '.join(SUPPORTED_CLASSES)}. "
            f"Unsupported by this checkpoint: {', '.join(UNSUPPORTED_CLASSES)}."
        ),
        limitations=[
            "Bounding-box area is an approximation of visible damage coverage.",
            "Depth cannot be measured from a single 2D photograph.",
            "AI output is preliminary guidance subject to municipal officer verification.",
        ],
        manual_verification_status="PENDING_OFFICER_REVIEW",
        annotated_image_base64=annotated_b64,
    )
