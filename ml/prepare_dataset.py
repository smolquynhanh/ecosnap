#!/usr/bin/env python3
"""
Gom và ánh xạ các bộ dữ liệu rác công khai (Kaggle Garbage Classification 12-class,
TrashNet 6-class, E-Waste (dạng thư mục theo lớp; TACO dùng annotation COCO nên script này KHÔNG đọc được)...) về đúng các thư mục chuẩn của EcoSnap:
  plastic, paper, metal, glass, organic, battery, electronics, general, not_waste
đồng thời chia sẵn tập `train/` và `val/` (mặc định 85% / 15%).
"""

from __future__ import annotations

import argparse
import hashlib
import random
import re
import shutil
from pathlib import Path

from attach_metadata import CANONICAL_CLASSES

# Ánh xạ tên thư mục phổ biến của các dataset công khai sang nhãn chuẩn EcoSnap
FOLDER_TO_ECOSNAP_CLASS: dict[str, str] = {
    # 1. plastic
    "plastic": "plastic",
    "plastics": "plastic",
    # 2. paper
    "paper": "paper",
    "cardboard": "paper",
    "carton": "paper",
    # 3. metal
    "metal": "metal",
    "cans": "metal",
    "aluminum": "metal",
    # 4. glass
    "glass": "glass",
    "brown-glass": "glass",
    "green-glass": "glass",
    "white-glass": "glass",
    "brown_glass": "glass",
    "green_glass": "glass",
    "white_glass": "glass",
    # 5. organic
    "organic": "organic",
    "biological": "organic",
    "food": "organic",
    "food_waste": "organic",
    "compost": "organic",
    # 6. battery
    "battery": "battery",
    "batteries": "battery",
    "hazardous": "battery",
    # 7. electronics
    "electronics": "electronics",
    "e-waste": "electronics",
    "ewaste": "electronics",
    "e_waste": "electronics",
    "keyboard": "electronics",
    "mouse": "electronics",
    "mobile": "electronics",
    "pcb": "electronics",
    "computer": "electronics",
    "laptop": "electronics",
    "player": "electronics",
    "printer": "electronics",
    "speaker": "electronics",
    "television": "electronics",
    "microwave": "electronics",
    "washing machine": "electronics",
    "washing_machine": "electronics",
    # 8. general (rác sinh hoạt khác / không tái chế)
    "general": "general",
    "trash": "general",
    "other": "general",
    "clothes": "general",
    "shoes": "general",
    "textile": "general",
    # 9. không phải rác (nhận cả thư mục con, xem folder_class)
    "not_waste": "not_waste",
}

IMAGE_EXTENSIONS: set[str] = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


def dhash(path: Path) -> str | None:
    """Perceptual hash (difference hash 9x8) để loại ảnh gần trùng; None nếu không đọc được."""
    try:
        from PIL import Image

        with Image.open(path) as im:
            px = list(im.convert("L").resize((9, 8)).getdata())
    except Exception:
        return None
    bits = "".join("1" if px[r * 9 + c] > px[r * 9 + c + 1] else "0" for r in range(8) for c in range(8))
    return f"{int(bits, 2):016x}"


def group_key(path: Path) -> str:
    """Các bbox cắt từ cùng một ảnh TACO (taco_<image_id>_<ann_id>) phải nằm cùng train hoặc val."""
    m = re.match(r"^(taco_\d+)_\d+", path.stem)
    return m.group(1) if m else str(path)


def folder_class(path: Path, src_root: Path) -> str | None:
    """Lớp EcoSnap của ảnh theo tên thư mục. Mọi ảnh nằm sâu trong thư mục `not_waste/` đều là not_waste."""
    parents = [p.strip().lower() for p in path.relative_to(src_root.parent).parts[:-1]]
    if "not_waste" in parents:
        return "not_waste"
    return FOLDER_TO_ECOSNAP_CLASS.get(path.parent.name.strip().lower())


def collect_mapped_images(source_dirs: list[Path], near_dedup: bool = True) -> dict[str, list[Path]]:
    buckets: dict[str, list[Path]] = {cls: [] for cls in CANONICAL_CLASSES}
    seen_hashes: set[str] = set()
    skipped_folders: set[str] = set()
    near_dups = 0

    for src_root in source_dirs:
        if not src_root.exists():
            raise FileNotFoundError(f"Không tìm thấy thư mục nguồn: {src_root}")
        for path in sorted(src_root.rglob("*")):
            if not path.is_file() or path.suffix.lower() not in IMAGE_EXTENSIONS:
                continue
            target_cls = folder_class(path, src_root)
            if target_cls is None:
                skipped_folders.add(path.parent.name.strip().lower())
                continue
            file_hash = hashlib.sha256(path.read_bytes()).hexdigest()
            if file_hash in seen_hashes:
                continue
            seen_hashes.add(file_hash)
            if near_dedup:
                ph = dhash(path)
                if ph is not None:
                    key = f"{target_cls}:{ph}"
                    if key in seen_hashes:
                        near_dups += 1
                        continue
                    seen_hashes.add(key)
            buckets[target_cls].append(path)

    if near_dups:
        print(f"[DEDUP] Đã loại {near_dups} ảnh gần trùng (perceptual hash).")
    if skipped_folders:
        print(f"[LƯU Ý] Đã bỏ qua các thư mục chưa có quy tắc ánh xạ: {sorted(skipped_folders)}")
    return buckets


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Chuẩn bị dữ liệu ImageFolder (train/val) cho EcoSnap MobileNetV3."
    )
    parser.add_argument(
        "--sources",
        type=Path,
        nargs="+",
        required=True,
        help="Một hoặc nhiều thư mục dataset nguồn (VD: Kaggle Garbage 12 classes, TrashNet, E-Waste)",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("datasets/ecosnap_dataset"),
        help="Thư mục đích chứa train/ và val/",
    )
    parser.add_argument("--val-ratio", type=float, default=0.15, help="Tỷ lệ tập validation (0..0.5)")
    parser.add_argument(
        "--max-per-class",
        type=int,
        default=0,
        help="Giới hạn số ảnh tối đa mỗi lớp để cân bằng (0 = không giới hạn)",
    )
    parser.add_argument("--no-near-dedup", action="store_true", help="Tắt loại ảnh gần trùng bằng perceptual hash")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    rng = random.Random(args.seed)
    buckets = collect_mapped_images(args.sources, near_dedup=not args.no_near_dedup)

    for split in ("train", "val"):
        for cls in CANONICAL_CLASSES:
            (args.output_dir / split / cls).mkdir(parents=True, exist_ok=True)

    print("\nThống kê phân bổ dữ liệu EcoSnap:")
    print(f"{'Nhãn':<14} {'Tổng':>8} {'Train':>8} {'Val':>8}")
    print("-" * 42)
    for cls in CANONICAL_CLASSES:
        items = list(buckets[cls])
        rng.shuffle(items)
        if args.max_per_class > 0:
            items = items[: args.max_per_class]

        n_val = max(1, int(len(items) * args.val_ratio)) if len(items) >= 5 else 0
        # Chia theo NHÓM (cùng ảnh gốc thì cùng phía) để không rò rỉ giữa train và val
        groups: dict[str, list[Path]] = {}
        for it in items:
            groups.setdefault(group_key(it), []).append(it)
        group_list = list(groups.values())
        rng.shuffle(group_list)
        val_items: list[Path] = []
        train_items: list[Path] = []
        for g in group_list:
            (val_items if len(val_items) < n_val else train_items).extend(g)

        for idx, src in enumerate(train_items):
            dst = args.output_dir / "train" / cls / f"{cls}_{idx:05d}{src.suffix.lower()}"
            shutil.copy2(src, dst)
        for idx, src in enumerate(val_items):
            dst = args.output_dir / "val" / cls / f"{cls}_val_{idx:05d}{src.suffix.lower()}"
            shutil.copy2(src, dst)

        print(f"{cls:<14} {len(items):>8} {len(train_items):>8} {len(val_items):>8}")
        if len(train_items) == 0:
            print(f"  [CẢNH BÁO] Lớp '{cls}' đang trống! Hãy bổ sung thêm ảnh cho lớp này trước khi train.")

    print(f"\n[HOÀN TẤT] Dữ liệu đã sẵn sàng tại: {args.output_dir.resolve()}")


if __name__ == "__main__":
    main()
