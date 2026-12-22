"""Build the training and holdout sets and record only the images actually copied."""
from __future__ import annotations

import csv
import hashlib
import shutil
import tempfile
import zipfile
from pathlib import Path

from attach_metadata import CANONICAL_CLASSES

IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


def merge_training_workspace(
    train_dir: Path,
    feedback_zip: Path | None,
    feedback_oversample: int,
    workspace_train_dir: Path,
    holdout_dir: Path | None = None,
    holdout_percent: int = 20,
    usage: dict[str, list[int]] | None = None,
) -> dict[str, int]:
    """Gộp tập train gốc với ảnh báo sai đã được Admin duyệt từ gói ZIP Active Learning.

    Một phần ảnh feedback (mặc định 20%, chọn ổn định theo hash tên tệp nên các lần retrain
    giữ nguyên tập này, miễn là ZIP chứa TOÀN BỘ mẫu đã duyệt) được tách vào `holdout_dir` làm tập "real-world val": KHÔNG bao giờ đưa vào train.
    """
    counts: dict[str, int] = {cls: 0 for cls in CANONICAL_CLASSES}
    for cls in CANONICAL_CLASSES:
        src_cls = train_dir / cls
        dst_cls = workspace_train_dir / cls
        dst_cls.mkdir(parents=True, exist_ok=True)
        if not src_cls.is_dir():
            raise FileNotFoundError(
                f"Thiếu thư mục lớp '{cls}' trong {train_dir}. Cần đủ {len(CANONICAL_CLASSES)} lớp: {CANONICAL_CLASSES}"
            )
        for img in src_cls.iterdir():
            if img.is_file() and img.suffix.lower() in IMAGE_EXTENSIONS:
                shutil.copy2(img, dst_cls / f"base_{img.name}")
                counts[cls] += 1

    if holdout_dir is not None:
        for cls in CANONICAL_CLASSES:  # Keras yêu cầu đủ thư mục khi truyền class_names
            (holdout_dir / cls).mkdir(parents=True, exist_ok=True)

    if feedback_zip is not None:
        if not feedback_zip.is_file():
            raise FileNotFoundError(f"Không tìm thấy gói feedback ZIP: {feedback_zip}")
        added = 0
        held = 0
        with tempfile.TemporaryDirectory() as extract_dir:
            extract_root = Path(extract_dir)
            with zipfile.ZipFile(feedback_zip, "r") as zf:
                zf.extractall(extract_root)
            with (extract_root / "manifest.csv").open(encoding="utf-8", newline="") as manifest:
                ids = {row["zip_entry_path"]: int(row["feedback_id"]) for row in csv.DictReader(manifest)}
            for cls in CANONICAL_CLASSES:
                fb_cls_dir = extract_root / cls
                if not fb_cls_dir.is_dir():
                    continue
                for img in fb_cls_dir.iterdir():
                    if not img.is_file() or img.suffix.lower() not in IMAGE_EXTENSIONS:
                        continue
                    feedback_id = ids[img.relative_to(extract_root).as_posix()]
                    bucket = int(hashlib.sha1(img.name.encode("utf-8")).hexdigest(), 16) % 100
                    if holdout_dir is not None and bucket < holdout_percent:
                        shutil.copy2(img, holdout_dir / cls / f"rw_{img.name}")
                        if usage is not None:
                            usage["holdout_ids"].append(feedback_id)
                        held += 1
                        continue
                    if usage is not None:
                        usage["feedback_ids"].append(feedback_id)
                    for rep in range(max(1, feedback_oversample)):
                        dst_name = f"fb_r{rep}_{img.name}"
                        shutil.copy2(img, workspace_train_dir / cls / dst_name)
                        counts[cls] += 1
                        added += 1
        print(f"[ACTIVE LEARNING] Đã trộn thêm {added} mẫu ảnh thực tế (oversample={feedback_oversample}); giữ {held} ảnh làm real-world val.")

    for cls, cnt in counts.items():
        if cnt == 0:
            raise ValueError(f"Lớp '{cls}' không có ảnh huấn luyện nào!")
    return counts
