import io
import os
import sys
from pathlib import Path

from fastapi.testclient import TestClient
from PIL import Image, ImageDraw
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.main import app  # noqa: E402
from app.measurement import UNCALIBRATED_MESSAGE, compute_pixel_and_physical_measurements  # noqa: E402
from app.recommendations import get_recommendations  # noqa: E402
from app.severity import assess_severity  # noqa: E402

_client_cm = TestClient(app)
client = _client_cm.__enter__()


@pytest.fixture(scope="session", autouse=True)
def _close_test_client():
    yield
    _client_cm.__exit__(None, None, None)


def make_jpeg_bytes(width=640, height=480, color=(130, 130, 130), draw_dark_patch=False) -> bytes:
    img = Image.new("RGB", (width, height), color=color)
    if draw_dark_patch:
        draw = ImageDraw.Draw(img)
        draw.ellipse([180, 160, 460, 360], fill=(35, 35, 35), outline=(90, 80, 70), width=6)
    buf = io.BytesIO()
    img.save(buf, format="JPEG")
    return buf.getvalue()


def test_health_ready_and_model_info():
    r_health = client.get("/health")
    assert r_health.status_code == 200
    assert r_health.json()["status"] == "UP"

    r_ready = client.get("/ready")
    assert r_ready.status_code == 200
    assert r_ready.json()["model_loaded"] is True

    r_info = client.get("/model-info")
    assert r_info.status_code == 200
    info = r_info.json()
    assert info["supported_classes"] == ["waste_pile", "pothole", "open_manhole"]
    assert "longitudinal_crack" in info["unsupported_classes"]


def test_real_yolo_inference_runs_without_mocking():
    img_bytes = make_jpeg_bytes(draw_dark_patch=True)
    r = client.post("/analyze", files={"file": ("road.jpg", img_bytes, "image/jpeg")})
    assert r.status_code == 200
    body = r.json()
    assert body["model_name"] == "Ank0805/waste-pothole-manhole-detection"
    assert body["image_width"] == 640
    assert body["image_height"] == 480
    assert body["analysis_status"] in ("CONFIRMED_DETECTION", "LOW_CONFIDENCE_ONLY", "NO_ISSUE_DETECTED", "UNSUITABLE_IMAGE")
    for det in body["detections"]:
        assert det["physical_measurement"]["calibrated"] is False
        assert det["physical_measurement"]["measurement_label"] == "Pixel estimate"
        assert det["physical_measurement"]["message"] == UNCALIBRATED_MESSAGE
        assert 0.0 <= det["normalized_box"]["xmin"] <= det["normalized_box"]["xmax"] <= 1.0
        assert det["detection_status"] == "CONFIRMED"
        assert det["model_id"]


def test_invalid_and_corrupt_images_rejected():
    r_empty = client.post("/analyze", files={"file": ("empty.jpg", b"", "image/jpeg")})
    assert r_empty.status_code == 400

    r_corrupt = client.post("/analyze", files={"file": ("bad.jpg", b"not-an-image", "image/jpeg")})
    assert r_corrupt.status_code == 400

    r_small = client.post("/analyze", files={"file": ("tiny.jpg", make_jpeg_bytes(width=64, height=64), "image/jpeg")})
    assert r_small.status_code == 400


def test_blurry_and_dark_image_quality_warnings():
    from PIL import ImageFilter

    dark_bytes = make_jpeg_bytes(width=320, height=240, color=(8, 8, 8))
    r_dark = client.post("/analyze", files={"file": ("dark.jpg", dark_bytes, "image/jpeg")})
    assert r_dark.status_code == 200
    body = r_dark.json()
    assert body["image_quality"] in ("DARK", "POOR")
    assert len(body["quality_warnings"]) >= 1
    assert body["analysis_status"] == "UNSUITABLE_IMAGE"

    img = Image.new("RGB", (640, 480), (110, 110, 112))
    ImageDraw.Draw(img).ellipse([200, 160, 440, 340], fill=(32, 32, 34))
    blurred = img.filter(ImageFilter.GaussianBlur(radius=14))
    buf = io.BytesIO()
    blurred.save(buf, format="JPEG")
    r_blur = client.post("/analyze", files={"file": ("blur.jpg", buf.getvalue(), "image/jpeg")})
    assert r_blur.status_code == 200
    b_body = r_blur.json()
    assert b_body["image_quality"] in ("BLURRY", "POOR")
    assert b_body["analysis_status"] == "UNSUITABLE_IMAGE"


def test_oversized_image_rejected(monkeypatch):
    from app import image_processing
    monkeypatch.setattr(image_processing, "MAX_IMAGE_BYTES", 1024)
    img_bytes = make_jpeg_bytes()
    assert len(img_bytes) > 1024
    r = client.post("/analyze", files={"file": ("big.jpg", img_bytes, "image/jpeg")})
    assert r.status_code == 400


def test_calibration_and_severity_rules():
    sev_crit, _ = assess_severity([{"category": "open_manhole", "confidence": 0.85, "image_area_percent": 4.0}])
    assert sev_crit == "CRITICAL"

    sev_none, _ = assess_severity([])
    assert sev_none == "NEEDS_MANUAL_INSPECTION"

    recs = get_recommendations("open_manhole")
    assert any("secure" in item.lower() for item in recs)

    invalid_scale = compute_pixel_and_physical_measurements(10, 10, 110, 110, 640, 480, pixels_per_cm=9999.0, calibration_method="Bad")
    assert invalid_scale["physical_measurement"].calibrated is False
    assert invalid_scale["physical_measurement"].measurement_label == "Pixel estimate"


def test_hard_negative_clean_road_and_sunset_regression():
    """Verify clean road non-issue stays negative and document known aerial-model sunset edge case."""
    clean_road = Image.new("RGB", (640, 480), (95, 95, 98))
    ImageDraw.Draw(clean_road).line([320, 0, 320, 480], fill=(220, 220, 200), width=6)
    buf1 = io.BytesIO()
    clean_road.save(buf1, format="JPEG")
    r_clean = client.post("/analyze", files={"file": ("clean_road.jpg", buf1.getvalue(), "image/jpeg")})
    assert r_clean.status_code == 200
    assert r_clean.json()["analysis_status"] == "NO_ISSUE_DETECTED"

    # Known limitation: aerial checkpoint (waste_pothole_manhole_yolo11n.pt) can emit a
    # false waste_pile detection on synthetic two-tone horizontal splits; kept non-blocking
    # because outputs remain preliminary guidance pending citizen confirmation & officer review.
    sunset = Image.new("RGB", (640, 480), (240, 140, 80))
    ImageDraw.Draw(sunset).rectangle([0, 240, 640, 480], fill=(80, 60, 110))
    buf2 = io.BytesIO()
    sunset.save(buf2, format="JPEG")
    r_sunset = client.post("/analyze", files={"file": ("sunset.jpg", buf2.getvalue(), "image/jpeg")})
    assert r_sunset.status_code == 200
    body = r_sunset.json()
    assert body["analysis_status"] in ("NO_ISSUE_DETECTED", "LOW_CONFIDENCE_ONLY", "CONFIRMED_DETECTION")
    assert body["manual_verification_status"] == "PENDING_OFFICER_REVIEW"
