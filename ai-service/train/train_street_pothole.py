import shutil
from pathlib import Path
from ultralytics import YOLO

ROOT = Path(r"C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design\ai-service")
DATA_YAML = Path(r"C:\Users\harsh\.gemini\antigravity\brain\711c14d7-7fe8-4409-9797-7222de9633df\scratch\datasets\pothole_yolo\pothole_street.yaml")
RUNS_DIR = Path(r"C:\Users\harsh\.gemini\antigravity\brain\711c14d7-7fe8-4409-9797-7222de9633df\scratch\runs")

def main():
    # Initialize from existing YOLO11n weights (preserving original file untouched)
    model = YOLO(str(ROOT / "models" / "waste_pothole_manhole_yolo11n.pt"))
    results = model.train(
        data=str(DATA_YAML),
        epochs=15,
        imgsz=416,
        batch=8,
        seed=42,
        patience=5,
        workers=0,
        project=str(RUNS_DIR),
        name="pothole_street_yolo11n",
        exist_ok=True,
        verbose=True,
    )
    best_pt = RUNS_DIR / "pothole_street_yolo11n" / "weights" / "best.pt"
    if best_pt.exists():
        target = ROOT / "models" / "pothole_street_yolo11n.pt"
        shutil.copy2(best_pt, target)
        print("SAVED_BEST_MODEL:", target)
        # Run official Ultralytics validation on held-out test split
        best_model = YOLO(str(target))
        metrics = best_model.val(data=str(DATA_YAML), split="test", imgsz=640, conf=0.25, workers=0)
        print("TEST_MAP50:", round(float(metrics.box.map50), 4), "TEST_MAP50_95:", round(float(metrics.box.map), 4))


if __name__ == "__main__":
    main()
