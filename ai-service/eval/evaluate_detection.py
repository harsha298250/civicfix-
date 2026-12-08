import argparse
import time
from pathlib import Path
from typing import Dict, List, Tuple
from PIL import Image
from ultralytics import YOLO


def compute_iou(box_a: List[float], box_b: List[float]) -> float:
    ax1, ay1, ax2, ay2 = box_a
    bx1, by1, bx2, by2 = box_b
    ix1, iy1 = max(ax1, bx1), max(ay1, by1)
    ix2, iy2 = min(ax2, bx2), min(ay2, by2)
    iw, ih = max(0.0, ix2 - ix1), max(0.0, iy2 - iy1)
    inter = iw * ih
    if inter <= 0.0:
        return 0.0
    area_a = max(0.0, ax2 - ax1) * max(0.0, ay2 - ay1)
    area_b = max(0.0, bx2 - bx1) * max(0.0, by2 - by1)
    union = area_a + area_b - inter
    return inter / union if union > 0.0 else 0.0


def load_yolo_labels(label_path: Path, img_w: int, img_h: int, class_map: Dict[int, str]) -> List[Tuple[str, List[float]]]:
    gts = []
    if not label_path.exists():
        return gts
    for line in label_path.read_text(encoding="utf-8").splitlines():
        parts = line.strip().split()
        if len(parts) < 5:
            continue
        cid = int(float(parts[0]))
        cx, cy, w, h = [float(x) for x in parts[1:5]]
        xmin = (cx - w / 2.0) * img_w
        ymin = (cy - h / 2.0) * img_h
        xmax = (cx + w / 2.0) * img_w
        ymax = (cy + h / 2.0) * img_h
        cname = class_map.get(cid, str(cid))
        gts.append((cname, [xmin, ymin, xmax, ymax]))
    return gts


def evaluate(model_paths: List[Path], images_dir: Path, labels_dir: Path, conf_thresh: float = 0.25, iou_thresh: float = 0.50, target_class: str = "pothole"):
    t0 = time.perf_counter()
    models = [YOLO(str(p)) for p in model_paths]
    load_time_s = round(time.perf_counter() - t0, 3)

    img_files = sorted([p for p in images_dir.iterdir() if p.suffix.lower() in (".jpg", ".jpeg", ".png", ".webp")])
    tp = fp = fn = 0
    latencies_ms = []
    confidences = []
    misclassified_as = {}

    for img_path in img_files:
        with Image.open(img_path) as im:
            w, h = im.size
        gt_boxes = [b for (cname, b) in load_yolo_labels(labels_dir / f"{img_path.stem}.txt", w, h, {0: target_class}) if cname == target_class]

        t1 = time.perf_counter()
        preds = []
        for m in models:
            res = m.predict(source=str(img_path), conf=conf_thresh, imgsz=640, iou=0.45, verbose=False)
            if res and res[0].boxes is not None:
                names = res[0].names or m.names
                for i in range(len(res[0].boxes)):
                    cid = int(res[0].boxes.cls[i].item())
                    raw_name = str(names.get(cid, str(cid)))
                    norm_name = target_class if raw_name == "0" else raw_name
                    conf = float(res[0].boxes.conf[i].item())
                    xyxy = res[0].boxes.xyxy[i].tolist()
                    preds.append((norm_name, conf, xyxy))
        latencies_ms.append((time.perf_counter() - t1) * 1000.0)

        preds.sort(key=lambda x: x[1], reverse=True)
        matched_gt = set()

        for pred_cls, pred_conf, pred_box in preds:
            confidences.append(pred_conf)
            if pred_cls != target_class:
                misclassified_as[pred_cls] = misclassified_as.get(pred_cls, 0) + 1
                fp += 1
                continue
            best_iou = 0.0
            best_idx = -1
            for idx, gt_box in enumerate(gt_boxes):
                if idx in matched_gt:
                    continue
                iou = compute_iou(pred_box, gt_box)
                if iou > best_iou:
                    best_iou = iou
                    best_idx = idx
            if best_idx >= 0 and best_iou >= iou_thresh:
                matched_gt.add(best_idx)
                tp += 1
            else:
                fp += 1

        fn += len(gt_boxes) - len(matched_gt)

    prec = tp / (tp + fp) if (tp + fp) > 0 else 0.0
    rec = tp / (tp + fn) if (tp + fn) > 0 else 0.0
    f1 = (2 * prec * rec / (prec + rec)) if (prec + rec) > 0 else 0.0
    avg_ms = sum(latencies_ms) / len(latencies_ms) if latencies_ms else 0.0

    print(f"MODELS: {[p.name for p in model_paths]} | IMAGES: {len(img_files)} | CONF: {conf_thresh} | IoU: {iou_thresh}")
    print(f"LOAD_TIME_S: {load_time_s} | AVG_LATENCY_MS: {avg_ms:.1f}")
    print(f"TP={tp} FP={fp} FN={fn} | Precision={prec:.4f} Recall={rec:.4f} F1={f1:.4f}")
    print(f"MISCLASSIFIED_OTHER_CLASSES: {misclassified_as}")
    if confidences:
        print(f"CONF_MIN={min(confidences):.4f} CONF_MAX={max(confidences):.4f} CONF_AVG={sum(confidences)/len(confidences):.4f}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--models", nargs="+", required=True)
    parser.add_argument("--images", required=True)
    parser.add_argument("--labels", required=True)
    parser.add_argument("--conf", type=float, default=0.25)
    args = parser.parse_args()
    evaluate([Path(m) for m in args.models], Path(args.images), Path(args.labels), conf_thresh=args.conf)
