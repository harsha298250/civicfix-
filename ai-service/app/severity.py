from typing import List, Tuple


def assess_severity(detections: List[dict]) -> Tuple[str, str]:
    """
    Transparent rule-based severity engine.
    Confidence is NEVER treated as severity; category hazard, visible coverage %,
    detection count, and calibrated physical area drive the assessment.
    """
    if not detections:
        return (
            "NEEDS_MANUAL_INSPECTION",
            "No supported defects (pothole, open_manhole, waste_pile) were detected above confidence threshold; manual officer inspection is required."
        )

    categories = {d["category"] for d in detections}
    max_coverage = max(d["image_area_percent"] for d in detections)
    total_coverage = min(100.0, round(sum(d["image_area_percent"] for d in detections), 2))
    calibrated_areas = [
        d["physical_measurement"].visible_area_cm2
        for d in detections
        if d.get("physical_measurement") and d["physical_measurement"].calibrated and d["physical_measurement"].visible_area_cm2 is not None
    ]
    max_area_cm2 = max(calibrated_areas) if calibrated_areas else None

    if "open_manhole" in categories:
        return (
            "CRITICAL",
            f"Uncovered manhole hazard detected ({len(detections)} detection(s), {total_coverage}% frame coverage). Immediate pedestrian and traffic fall risk requires urgent baricading and cover replacement."
        )

    if "pothole" in categories:
        if max_coverage >= 15.0 or (max_area_cm2 is not None and max_area_cm2 >= 2500.0) or len(detections) >= 4:
            return (
                "HIGH",
                f"Extensive road pothole damage detected ({len(detections)} detection(s), max single coverage {max_coverage}%, total {total_coverage}%). High risk of vehicle damage and water ponding."
            )
        if max_coverage >= 4.0 or (max_area_cm2 is not None and max_area_cm2 >= 600.0):
            return (
                "MEDIUM",
                f"Moderate pothole surface damage detected ({len(detections)} detection(s), {total_coverage}% frame coverage). Recommended for scheduled municipal patching."
            )
        return (
            "LOW",
            f"Localized minor pothole detected ({total_coverage}% frame coverage). Monitor and schedule routine surface repair."
        )

    if "waste_pile" in categories:
        if max_coverage >= 20.0 or total_coverage >= 30.0:
            return (
                "HIGH",
                f"Large solid waste accumulation detected ({total_coverage}% frame coverage). Urgent sanitation clearance recommended to prevent drainage blockage."
            )
        if max_coverage >= 6.0:
            return (
                "MEDIUM",
                f"Moderate roadside waste accumulation detected ({total_coverage}% frame coverage). Schedule sanitation crew collection."
            )
        return (
            "LOW",
            f"Small waste pile detected ({total_coverage}% frame coverage). Assign routine street sweeping."
        )

    return (
        "NEEDS_MANUAL_INSPECTION",
        "Detected object requires manual municipal verification."
    )
