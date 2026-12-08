import base64
import io
from typing import List, Tuple
import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageOps, ImageStat
from .config import ALLOWED_FORMATS, MAX_IMAGE_BYTES

MIN_IMAGE_WIDTH = 120
MIN_IMAGE_HEIGHT = 120


class ImageValidationError(ValueError):
    pass


def validate_and_sanitize_image(raw_bytes: bytes) -> Tuple[Image.Image, int, int]:
    if not raw_bytes:
        raise ImageValidationError("Uploaded image is empty.")
    if len(raw_bytes) > MAX_IMAGE_BYTES:
        raise ImageValidationError(f"Image exceeds maximum allowed size of {MAX_IMAGE_BYTES} bytes.")

    try:
        with Image.open(io.BytesIO(raw_bytes)) as img:
            if img.format not in ALLOWED_FORMATS:
                raise ImageValidationError(f"Unsupported image format: {img.format}. Allowed: JPEG, PNG, WEBP.")
            img.load()
            clean = ImageOps.exif_transpose(img).convert("RGB")
            if clean.width < MIN_IMAGE_WIDTH or clean.height < MIN_IMAGE_HEIGHT:
                raise ImageValidationError(
                    f"Image resolution ({clean.width}x{clean.height}) is too small. "
                    f"Minimum required size is {MIN_IMAGE_WIDTH}x{MIN_IMAGE_HEIGHT} pixels."
                )
            return clean, clean.width, clean.height
    except ImageValidationError:
        raise
    except Exception as exc:
        raise ImageValidationError(f"Corrupt or unreadable image file: {exc}") from exc


def assess_image_quality(image: Image.Image) -> Tuple[str, List[str]]:
    """
    Deterministic quality assessment using luminance and OpenCV Laplacian variance.
    Flags dark, overexposed, or genuinely blurry photos without rejecting sharp dark defects.
    """
    gray = image.convert("L")
    luma_stat = ImageStat.Stat(gray)
    mean_luma = float(luma_stat.mean[0])

    # Downscale to max 320px edge for resolution-consistent Laplacian variance
    probe = gray.copy()
    probe.thumbnail((320, 320))
    lap_var = float(cv2.Laplacian(np.asarray(probe, dtype=np.uint8), cv2.CV_64F).var())

    warnings: List[str] = []
    if mean_luma < 38.0:
        warnings.append("Image is very dark; retake in brighter lighting for reliable defect detection.")
    elif mean_luma > 238.0:
        warnings.append("Image appears overexposed; glare may hide surface details.")

    if lap_var < 35.0:
        warnings.append("Image appears blurry or out of focus; hold the camera steady and focus on the defect.")

    if len(warnings) >= 2:
        return "POOR", warnings
    if any("dark" in w.lower() for w in warnings):
        return "DARK", warnings
    if any("overexposed" in w.lower() for w in warnings):
        return "OVEREXPOSED", warnings
    if any("blurry" in w.lower() for w in warnings):
        return "BLURRY", warnings
    return "GOOD", []


def render_annotated_image_base64(image: Image.Image, detections: List[dict]) -> str:
    annotated = image.copy()
    draw = ImageDraw.Draw(annotated)
    color_map = {
        "pothole": "#DC2626",
        "open_manhole": "#B91C1C",
        "waste_pile": "#D97706",
    }
    for det in detections:
        box = det["bounding_box"]
        cat = det["category"]
        conf = det["confidence"]
        color = color_map.get(cat, "#0D9488")
        coords = [box["xmin"], box["ymin"], box["xmax"], box["ymax"]]
        draw.rectangle(coords, outline=color, width=3)
        label = f"{cat} ({conf:.0%})"
        text_y = max(0, box["ymin"] - 14)
        draw.rectangle([box["xmin"], text_y, box["xmin"] + len(label) * 7 + 8, text_y + 14], fill=color)
        draw.text((box["xmin"] + 4, text_y + 2), label, fill="#FFFFFF")

    buf = io.BytesIO()
    annotated.save(buf, format="JPEG", quality=85)
    return base64.b64encode(buf.getvalue()).decode("ascii")
