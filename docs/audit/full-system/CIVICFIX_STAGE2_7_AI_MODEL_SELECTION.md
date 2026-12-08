# CIVICFIX STAGE 2.7 — AI MODEL SELECTION REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## Candidate Evaluation (Verified via Hugging Face Hub API)

| Candidate | Format / Weights | License | Architecture | Supported Classes | Decision |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `Ank0805/waste-pothole-manhole-detection` | `waste , pothole and open manhole detection.pt` (`5,513,050` bytes) | **MIT** | **Ultralytics YOLO11n** (`640×640`) | `waste_pile`, `pothole`, `open_manhole` | **SELECTED** |
| `cvtechniques/road-damage-detection-yolov11` | `README.md`, `Picture1.jpg`, `results.png`, `val_batch0_pred.jpg` (no `.pt`/`.onnx` weights) | `cc-by-4.0` | YOLOv11 | N/A (weights absent in repo) | Rejected (no runnable weights) |

## Unsupported Categories Disclosure
- This checkpoint supports **`pothole`**, **`open_manhole`**, and **`waste_pile`**.
- Road crack subclasses (`longitudinal_crack`, `transverse_crack`, `alligator_crack`) are explicitly reported as unsupported by this checkpoint rather than fabricated.
- Local model stored at `ai-service/models/waste_pothole_manhole_yolo11n.pt` and verified with `ultralytics-8.4.230` (`YOLO(model_path)`).
