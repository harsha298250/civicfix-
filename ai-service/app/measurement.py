from typing import Optional
from .schemas import PhysicalMeasurement


UNCALIBRATED_MESSAGE = (
    "Physical dimensions cannot be reliably determined from this image. "
    "On-site measurement is required."
)

INVALID_CALIBRATION_MESSAGE = (
    "Provided reference scale is outside valid planar calibration bounds; "
    "only image-space pixel estimates are reported."
)


def compute_pixel_and_physical_measurements(
    xmin: float,
    ymin: float,
    xmax: float,
    ymax: float,
    img_width: int,
    img_height: int,
    pixels_per_cm: Optional[float] = None,
    calibration_method: Optional[str] = None,
) -> dict:
    px_w = max(1, int(round(xmax - xmin)))
    px_h = max(1, int(round(ymax - ymin)))
    px_area = px_w * px_h
    total_img_area = max(1, img_width * img_height)
    coverage_pct = round((px_area / total_img_area) * 100.0, 2)

    if pixels_per_cm is not None:
        if 1.0 <= pixels_per_cm <= 500.0 and calibration_method and calibration_method.strip():
            length_cm = round(max(px_w, px_h) / pixels_per_cm, 1)
            width_cm = round(min(px_w, px_h) / pixels_per_cm, 1)
            area_cm2 = round(px_area / (pixels_per_cm * pixels_per_cm), 1)
            phys = PhysicalMeasurement(
                calibrated=True,
                measurement_label="Calibrated estimate",
                length_cm=length_cm,
                width_cm=width_cm,
                visible_area_cm2=area_cm2,
                calibration_method=calibration_method.strip(),
                scale_pixels_per_cm=round(pixels_per_cm, 3),
                units="cm / cm2",
                uncertainty="±15% planar bounding-box estimate (depth not measured from single 2D image)",
                message="Calibrated planar surface estimate derived from reference scale; depth requires on-site gauge.",
            )
        else:
            phys = PhysicalMeasurement(
                calibrated=False,
                measurement_label="Pixel estimate",
                message=INVALID_CALIBRATION_MESSAGE,
            )
    else:
        phys = PhysicalMeasurement(
            calibrated=False,
            measurement_label="Pixel estimate",
            message=UNCALIBRATED_MESSAGE,
        )

    return {
        "pixel_width": px_w,
        "pixel_height": px_h,
        "pixel_area": px_area,
        "image_area_percent": coverage_pct,
        "measurement_type": "BOUNDING_BOX_ESTIMATE",
        "segmentation_area": None,
        "physical_measurement": phys,
    }
