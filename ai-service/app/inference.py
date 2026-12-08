import logging
import os
import tempfile
import time
import uuid
from datetime import datetime, timezone
from typing import Optional

logger = logging.getLogger("civicfix.ai.inference")

from .config import (
    CONFIDENCE_THRESHOLD,
    MODEL_NAME,
    MODEL_VERSION,
    POTHOLE_CONFIDENCE_THRESHOLD,
    SUPPORTED_CLASSES,
    UNSUPPORTED_CLASSES,
)
from .image_processing import (
    assess_image_quality,
    render_annotated_image_base64,
    validate_and_sanitize_image,
)
from .measurement import compute_pixel_and_physical_measurements
from .model_loader import get_model, get_pothole_model
from .recommendations import get_recommendations
from .schemas import AnalyzeResponse, BoundingBox, DetectionItem, NormalizedBox
from .severity import assess_severity

LOW_CONFIDENCE_PROBE_THRESHOLD = 0.10


def run_analysis(
    raw_bytes: bytes,
    pixels_per_cm: Optional[float] = None,
    calibration_method: Optional[str] = None,
) -> AnalyzeResponse:
    clean_img, img_w, img_h = validate_and_sanitize_image(raw_bytes)
    image_quality, quality_warnings = assess_image_quality(clean_img)
    model = get_model()
    pothole_model = get_pothole_model()

    tmp_path = None
    probe_conf = min(LOW_CONFIDENCE_PROBE_THRESHOLD, CONFIDENCE_THRESHOLD)
    try:
        with tempfile.NamedTemporaryFile(suffix=".jpg", delete=False) as tmp:
            tmp_path = tmp.name
            clean_img.save(tmp_path, format="JPEG", quality=92)

        t_base0 = time.perf_counter()
        results = model.predict(source=tmp_path, conf=probe_conf, imgsz=640, iou=0.45, verbose=False)
        base_ms = round((time.perf_counter() - t_base0) * 1000.0, 1)
        t_ph0 = time.perf_counter()
        pothole_results = (
            pothole_model.predict(source=tmp_path, conf=probe_conf, imgsz=640, iou=0.45, verbose=False)
            if pothole_model is not None
            else None
        )
        pothole_ms = round((time.perf_counter() - t_ph0) * 1000.0, 1) if pothole_model is not None else None
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass

    confirmed_raw = []
    low_conf_raw = []
    model_id = f"{MODEL_NAME}@{MODEL_VERSION}"
    pothole_model_id = "Ryukijano/Pothole-detection-Yolov8@yolo11n-street-1.0"

    def collect_predictions(pred_results, fallback_names, source_model_id, allowed_labels, specialist_name, inf_ms, conf_cutoff):
        if not pred_results or len(pred_results) == 0 or pred_results[0].boxes is None:
            return
        boxes = pred_results[0].boxes
        names = pred_results[0].names or fallback_names
        for i in range(len(boxes)):
            xyxy = boxes.xyxy[i].tolist()
            conf = float(boxes.conf[i].item())
            cls_idx = int(boxes.cls[i].item())
            label = str(names.get(cls_idx, f"class_{cls_idx}"))
            if label == "0":
                label = "pothole"
            logger.info(
                "YOLO raw detection (%s): class_id=%d class_name=%s conf=%.4f box=%s",
                source_model_id,
                cls_idx,
                label,
                conf,
                [round(float(v), 1) for v in xyxy],
            )
            if label not in SUPPORTED_CLASSES or label not in allowed_labels:
                continue
            xmin, ymin, xmax, ymax = [round(float(v), 2) for v in xyxy]
            norm_box = {
                "xmin": round(max(0.0, min(1.0, xmin / max(1, img_w))), 4),
                "ymin": round(max(0.0, min(1.0, ymin / max(1, img_h))), 4),
                "xmax": round(max(0.0, min(1.0, xmax / max(1, img_w))), 4),
                "ymax": round(max(0.0, min(1.0, ymax / max(1, img_h))), 4),
            }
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
            is_confirmed = conf >= conf_cutoff and image_quality != "POOR"
            item = {
                "detection_id": f"det-{uuid.uuid4().hex[:8]}",
                "category": label,
                "confidence": round(conf, 4),
                "detection_status": "CONFIRMED" if is_confirmed else "LOW_CONFIDENCE",
                "model_id": source_model_id,
                "specialist_used": specialist_name,
                "inference_ms": inf_ms,
                "bounding_box": {"xmin": xmin, "ymin": ymin, "xmax": xmax, "ymax": ymax},
                "normalized_box": norm_box,
                **meas,
            }
            if is_confirmed:
                confirmed_raw.append(item)
            else:
                low_conf_raw.append(item)

    if pothole_model is not None:
        collect_predictions(results, model.names, model_id, {"waste_pile", "open_manhole"}, "waste_open_manhole_specialist", base_ms, CONFIDENCE_THRESHOLD)
        collect_predictions(pothole_results, pothole_model.names, pothole_model_id, {"pothole"}, "street_pothole_specialist", pothole_ms, POTHOLE_CONFIDENCE_THRESHOLD)
    else:
        collect_predictions(results, model.names, model_id, set(SUPPORTED_CLASSES), "general_waste_pothole_manhole", base_ms, CONFIDENCE_THRESHOLD)

    confirmed_raw.sort(key=lambda d: d["confidence"], reverse=True)
    low_conf_raw.sort(key=lambda d: d["confidence"], reverse=True)

    primary_category = confirmed_raw[0]["category"] if confirmed_raw else None
    top_confidence = confirmed_raw[0]["confidence"] if confirmed_raw else None

    if confirmed_raw:
        analysis_status = "CONFIRMED_DETECTION"
    elif image_quality in ("DARK", "BLURRY", "POOR", "OVEREXPOSED"):
        analysis_status = "UNSUITABLE_IMAGE"
    elif low_conf_raw:
        analysis_status = "LOW_CONFIDENCE_ONLY"
    else:
        analysis_status = "NO_ISSUE_DETECTED"

    severity, severity_explanation = assess_severity(confirmed_raw)
    if analysis_status == "LOW_CONFIDENCE_ONLY":
        severity_explanation = (
            "Only low-confidence candidate detections were found below threshold "
            f"({CONFIDENCE_THRESHOLD:.2f}); not confirmed. Manual inspection required."
        )
    recommended_actions = get_recommendations(primary_category)
    annotated_b64 = render_annotated_image_base64(clean_img, confirmed_raw)

    def to_model(d: dict) -> DetectionItem:
        return DetectionItem(
            detection_id=d["detection_id"],
            category=d["category"],
            confidence=d["confidence"],
            detection_status=d["detection_status"],
            model_id=d["model_id"],
            specialist_used=d["specialist_used"],
            inference_ms=d["inference_ms"],
            bounding_box=BoundingBox(**d["bounding_box"]),
            normalized_box=NormalizedBox(**d["normalized_box"]),
            pixel_width=d["pixel_width"],
            pixel_height=d["pixel_height"],
            pixel_area=d["pixel_area"],
            image_area_percent=d["image_area_percent"],
            measurement_type=d["measurement_type"],
            segmentation_area=d["segmentation_area"],
            physical_measurement=d["physical_measurement"],
        )

    detection_models = [to_model(d) for d in confirmed_raw]
    low_conf_models = [to_model(d) for d in low_conf_raw]

    return AnalyzeResponse(
        model_name=MODEL_NAME,
        model_version=MODEL_VERSION,
        analysis_timestamp=datetime.now(timezone.utc).isoformat(),
        image_width=img_w,
        image_height=img_h,
        image_quality=image_quality,
        quality_warnings=quality_warnings,
        analysis_status=analysis_status,
        detection_count=len(detection_models),
        primary_category=primary_category,
        top_confidence=top_confidence,
        severity=severity,
        severity_explanation=severity_explanation,
        recommended_actions=recommended_actions,
        detections=detection_models,
        low_confidence_detections=low_conf_models,
        unsupported_categories_note=(
            f"Supported classes: {', '.join(SUPPORTED_CLASSES)}. "
            f"Unsupported by this checkpoint: {', '.join(UNSUPPORTED_CLASSES)}."
        ),
        limitations=[
            "Checkpoint trained on aerial_merged_dataset_v2; street-level oblique or water-filled potholes may be missed (NO_ISSUE_DETECTED is not proof no defect exists).",
            "Bounding-box area is an approximation of visible damage coverage.",
            "Depth cannot be measured from a single 2D photograph.",
            "AI output is preliminary guidance subject to municipal officer verification.",
        ],
        manual_verification_status="PENDING_OFFICER_REVIEW",
        annotated_image_base64=annotated_b64,
    )
