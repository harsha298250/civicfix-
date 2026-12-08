import shutil
from pathlib import Path
from ultralytics import YOLO

ROOT = Path(r"C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design\ai-service")
DATA_YAML = Path(r"C:\Users\harsh\.gemini\antigravity\brain\711c14d7-7fe8-4409-9797-7222de9633df\scratch\datasets\pothole_yolo\pothole_street.yaml")
RUNS_DIR = Path(r"C:\Users\harsh\.gemini\antigravity\brain\711c14d7-7fe8-4409-9797-7222de9633df\scratch\runs")


def main():
    model = YOLO(str(ROOT / "models" / "pothole_street_yolo11n.pt"))
    model.train(
        data=str(DATA_YAML),
        epochs=15,
        imgsz=416,
        batch=8,
        lr0=0.003,
        cos_lr=True,
        close_mosaic=8,
        seed=42,
        patience=5,
        workers=0,
        project=str(RUNS_DIR),
        name="pothole_street_v2",
        exist_ok=True,
        verbose=False,
    )
    best_pt = RUNS_DIR / "pothole_street_v2" / "weights" / "best.pt"
    if best_pt.exists():
        cand = ROOT / "models" / "pothole_street_yolo11n_v2_candidate.pt"
        shutil.copy2(best_pt, cand)
        print("SAVED_V2_CANDIDATE:", cand)


if __name__ == "__main__":
    main()
