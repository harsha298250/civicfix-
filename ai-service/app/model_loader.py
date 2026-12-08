import os
import threading
from typing import Any, Optional
from .config import (
    MODEL_PATH,
    POTHOLE_MODEL_PATH,
    MODEL_NAME,
    MODEL_VERSION,
    MODEL_LICENSE,
    SUPPORTED_CLASSES,
    UNSUPPORTED_CLASSES,
)

os.environ.setdefault("YOLO_AUTOINSTALL", "false")
os.environ.setdefault("ULTRALYTICS_OFFLINE", "true")

_model_lock = threading.Lock()
_model_instance: Optional[Any] = None
_pothole_model_instance: Optional[Any] = None


def get_model() -> Any:
    global _model_instance
    if _model_instance is None:
        with _model_lock:
            if _model_instance is None:
                if not MODEL_PATH.exists():
                    raise FileNotFoundError(f"Pretrained YOLO weights not found at {MODEL_PATH}")
                from PIL import Image
                from ultralytics import YOLO
                model = YOLO(str(MODEL_PATH))
                # Warm up PyTorch/Ultralytics once at load time so first /analyze avoids cold JIT timeout
                model.predict(source=Image.new("RGB", (64, 64)), imgsz=64, verbose=False)
                _model_instance = model
    return _model_instance


def get_pothole_model() -> Optional[Any]:
    global _pothole_model_instance
    if _pothole_model_instance is None and POTHOLE_MODEL_PATH.exists():
        with _model_lock:
            if _pothole_model_instance is None and POTHOLE_MODEL_PATH.exists():
                from PIL import Image
                from ultralytics import YOLO
                model = YOLO(str(POTHOLE_MODEL_PATH))
                model.predict(source=Image.new("RGB", (64, 64)), imgsz=64, verbose=False)
                _pothole_model_instance = model
    return _pothole_model_instance


def is_model_ready() -> bool:
    return MODEL_PATH.exists()


def get_model_info() -> dict:
    return {
        "model_name": MODEL_NAME,
        "model_version": MODEL_VERSION,
        "license": MODEL_LICENSE,
        "architecture": "Ultralytics YOLO11n",
        "model_path": MODEL_PATH.name,
        "weights_present": MODEL_PATH.exists(),
        "supported_classes": SUPPORTED_CLASSES,
        "unsupported_classes": UNSUPPORTED_CLASSES,
    }
