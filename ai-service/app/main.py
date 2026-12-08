import asyncio
from contextlib import asynccontextmanager
from typing import Optional
from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.concurrency import run_in_threadpool

from .config import AI_SERVICE_SECRET, INFERENCE_TIMEOUT_SECONDS, MAX_CONCURRENT_INFERENCE
from .image_processing import ImageValidationError
from .inference import run_analysis
from .model_loader import get_model, get_model_info, get_pothole_model, is_model_ready
from .schemas import AnalyzeResponse


@asynccontextmanager
async def lifespan(_app: FastAPI):
    if is_model_ready():
        await run_in_threadpool(get_model)
        await run_in_threadpool(get_pothole_model)
    yield


app = FastAPI(
    title="CivicFix AI Road Damage Inference Service",
    version="1.0.0",
    description="Lightweight YOLO11n inference service for pothole, open_manhole, and waste_pile detection.",
    lifespan=lifespan,
)

_semaphore = asyncio.Semaphore(MAX_CONCURRENT_INFERENCE)


@app.get("/health")
def health():
    return {"status": "UP", "service": "civicfix-ai-service"}


@app.get("/ready")
def ready():
    if not is_model_ready():
        raise HTTPException(status_code=503, detail="Pretrained model weights not found.")
    return {"status": "READY", "model_loaded": True}


@app.get("/model-info")
def model_info():
    return get_model_info()


@app.post("/analyze", response_model=AnalyzeResponse)
async def analyze_image(
    file: UploadFile = File(...),
    pixels_per_cm: Optional[float] = Form(default=None),
    calibration_method: Optional[str] = Form(default=None),
    x_ai_service_secret: Optional[str] = Header(default=None),
):
    if AI_SERVICE_SECRET and x_ai_service_secret != AI_SERVICE_SECRET:
        raise HTTPException(status_code=403, detail="Unauthorized AI service request.")

    raw_bytes = await file.read()
    try:
        async with _semaphore:
            return await asyncio.wait_for(
                run_in_threadpool(run_analysis, raw_bytes, pixels_per_cm, calibration_method),
                timeout=INFERENCE_TIMEOUT_SECONDS,
            )
    except ImageValidationError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except asyncio.TimeoutError as exc:
        raise HTTPException(status_code=504, detail="AI inference timed out.") from exc
    except FileNotFoundError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"AI inference failed: {exc}") from exc
