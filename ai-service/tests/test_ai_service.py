import io
import os
import sys
from pathlib import Path

from fastapi.testclient import TestClient
from PIL import Image, ImageDraw
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.main import app  # noqa: E402
from app.measurement import UNCALIBRATED_MESSAGE  # noqa: E402
from app.recommendations import get_recommendations  # noqa: E402
from app.severity import assess_severity  # noqa: E402

_client_cm = TestClient(app)
client = _client_cm.__enter__()


@pytest.fixture(scope="session", autouse=True)
def _close_test_client():
    yield
    _client_cm.__exit__(None, None, None)


def make_jpeg_bytes(width=640, height=480, draw_dark_patch=False) -> bytes:
    img = Image.new("RGB", (width, height), color=(130, 130, 130))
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
    assert info["model_name"] == "Ank0805/waste-pothole-manhole-detection"
    assert "pothole" in info["supported_classes"]
    assert "longitudinal_crack" in info["unsupported_classes"]


def test_real_yolo_inference_runs_without_mocking():
    img_bytes = make_jpeg_bytes(draw_dark_patch=True)
    r = client.post("/analyze", files={"file": ("road.jpg", img_bytes, "image/jpeg")})
    assert r.status_code == 200
    body = r.json()
    assert body["model_name"] == "Ank0805/waste-pothole-manhole-detection"
    assert body["image_width"] == 640
    assert body["image_height"] == 480
    assert body["annotated_image_base64"] is not None
    assert body["manual_verification_status"] == "PENDING_OFFICER_REVIEW"
    if body["detection_count"] == 0:
        assert body["severity"] == "NEEDS_MANUAL_INSPECTION"


def test_invalid_and_corrupt_images_rejected():
    r_empty = client.post("/analyze", files={"file": ("empty.jpg", b"", "image/jpeg")})
    assert r_empty.status_code == 400

    r_corrupt = client.post("/analyze", files={"file": ("bad.jpg", b"not-an-image", "image/jpeg")})
    assert r_corrupt.status_code == 400


def test_oversized_image_rejected(monkeypatch):
    monkeypatch.setattr("app.image_processing.MAX_IMAGE_BYTES", 500)
    big_bytes = make_jpeg_bytes(width=800, height=600)
    assert len(big_bytes) > 500
    r = client.post("/analyze", files={"file": ("big.jpg", big_bytes, "image/jpeg")})
    assert r.status_code == 400


def test_calibration_and_severity_rules():
    from app.measurement import compute_pixel_and_physical_measurements

    uncal = compute_pixel_and_physical_measurements(100, 100, 300, 250, 640, 480)
    assert uncal["pixel_width"] == 200
    assert uncal["pixel_height"] == 150
    assert uncal["pixel_area"] == 30000
    assert uncal["measurement_type"] == "BOUNDING_BOX_ESTIMATE"
    assert uncal["physical_measurement"].calibrated is False
    assert uncal["physical_measurement"].message == UNCALIBRATED_MESSAGE

    cal = compute_pixel_and_physical_measurements(100, 100, 300, 250, 640, 480, pixels_per_cm=5.0, calibration_method="A4_SHEET_REFERENCE")
    assert cal["physical_measurement"].calibrated is True
    assert cal["physical_measurement"].length_cm == 40.0
    assert cal["physical_measurement"].width_cm == 30.0
    assert cal["physical_measurement"].visible_area_cm2 == 1200.0

    sev_manhole, _ = assess_severity([{"category": "open_manhole", "image_area_percent": 3.0, "physical_measurement": uncal["physical_measurement"]}])
    assert sev_manhole == "CRITICAL"

    sev_pothole_med, _ = assess_severity([{"category": "pothole", "image_area_percent": 9.77, "physical_measurement": cal["physical_measurement"]}])
    assert sev_pothole_med == "MEDIUM"

    recs = get_recommendations("pothole")
    assert "Inspect depth and road-base condition." in recs
