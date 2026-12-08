from typing import List, Optional
from pydantic import BaseModel, Field


class BoundingBox(BaseModel):
    xmin: float
    ymin: float
    xmax: float
    ymax: float


class NormalizedBox(BaseModel):
    xmin: float
    ymin: float
    xmax: float
    ymax: float


class PhysicalMeasurement(BaseModel):
    calibrated: bool = False
    measurement_label: str = "Pixel estimate"
    length_cm: Optional[float] = None
    width_cm: Optional[float] = None
    visible_area_cm2: Optional[float] = None
    calibration_method: Optional[str] = None
    scale_pixels_per_cm: Optional[float] = None
    units: Optional[str] = None
    uncertainty: Optional[str] = None
    message: str


class DetectionItem(BaseModel):
    detection_id: str
    category: str
    confidence: float
    detection_status: str = "CONFIRMED"
    model_id: str = "Ank0805/waste-pothole-manhole-detection@yolo11n-1.0"
    specialist_used: str = "general_waste_manhole"
    inference_ms: Optional[float] = None
    bounding_box: BoundingBox
    normalized_box: NormalizedBox
    pixel_width: int
    pixel_height: int
    pixel_area: int
    image_area_percent: float
    measurement_type: str = "BOUNDING_BOX_ESTIMATE"
    segmentation_area: Optional[int] = None
    physical_measurement: PhysicalMeasurement


class AnalyzeResponse(BaseModel):
    model_name: str
    model_version: str
    analysis_timestamp: str
    image_width: int
    image_height: int
    image_quality: str = "GOOD"
    quality_warnings: List[str] = Field(default_factory=list)
    analysis_status: str = "NO_ISSUE_DETECTED"
    detection_count: int
    primary_category: Optional[str] = None
    top_confidence: Optional[float] = None
    severity: str
    severity_explanation: str
    recommended_actions: List[str] = Field(default_factory=list)
    detections: List[DetectionItem] = Field(default_factory=list)
    low_confidence_detections: List[DetectionItem] = Field(default_factory=list)
    unsupported_categories_note: str
    limitations: List[str] = Field(default_factory=list)
    manual_verification_status: str = "PENDING_OFFICER_REVIEW"
    annotated_image_base64: Optional[str] = None
