import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DEFAULT_MODEL_PATH = BASE_DIR / "models" / "waste_pothole_manhole_yolo11n.pt"
DEFAULT_POTHOLE_MODEL_PATH = BASE_DIR / "models" / "pothole_street_yolo11n.pt"

MODEL_PATH = Path(os.getenv("CIVICFIX_AI_MODEL_PATH", str(DEFAULT_MODEL_PATH)))
POTHOLE_MODEL_PATH = Path(os.getenv("CIVICFIX_AI_POTHOLE_MODEL_PATH", str(DEFAULT_POTHOLE_MODEL_PATH)))
MODEL_NAME = "Ank0805/waste-pothole-manhole-detection"
MODEL_VERSION = "yolo11n-1.0"
MODEL_LICENSE = "MIT"

MAX_IMAGE_BYTES = int(os.getenv("CIVICFIX_AI_MAX_IMAGE_BYTES", str(10 * 1024 * 1024)))  # 10 MB
INFERENCE_TIMEOUT_SECONDS = float(os.getenv("CIVICFIX_AI_TIMEOUT_SECONDS", "15.0"))
MAX_CONCURRENT_INFERENCE = int(os.getenv("CIVICFIX_AI_MAX_CONCURRENCY", "4"))
CONFIDENCE_THRESHOLD = float(os.getenv("CIVICFIX_AI_CONF_THRESHOLD", "0.25"))
POTHOLE_CONFIDENCE_THRESHOLD = float(os.getenv("CIVICFIX_AI_POTHOLE_CONF_THRESHOLD", "0.35"))
AI_SERVICE_SECRET = os.getenv("CIVICFIX_AI_SERVICE_SECRET", "")

ALLOWED_FORMATS = {"JPEG", "PNG", "WEBP"}
SUPPORTED_CLASSES = ["waste_pile", "pothole", "open_manhole"]
UNSUPPORTED_CLASSES = ["longitudinal_crack", "transverse_crack", "alligator_crack"]
