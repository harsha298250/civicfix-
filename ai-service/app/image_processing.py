import base64
import io
from typing import List, Tuple
from PIL import Image, ImageDraw, ImageOps, UnidentifiedImageError
from .config import ALLOWED_FORMATS, MAX_IMAGE_BYTES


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
            return clean, clean.width, clean.height
    except ImageValidationError:
        raise
    except Exception as exc:
        raise ImageValidationError(f"Corrupt or unreadable image file: {exc}") from exc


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
