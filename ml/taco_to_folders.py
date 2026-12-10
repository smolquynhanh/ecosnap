#!/usr/bin/env python3
"""
Chuyển TACO (annotation COCO) thành thư mục theo lớp để prepare_dataset.py đọc được.

Mỗi bounding box được cắt (kèm lề) và lưu vào <output>/<lớp>/, với <lớp> là một trong
plastic, paper, metal, glass, organic, battery, general (tên thư mục đã có trong prepare_dataset).
TACO không có lớp electronics. Giấy phép TACO: CC BY 4.0, cần ghi nguồn (xem DATASETS.md).

Dùng:
  python taco_to_folders.py --taco-dir data/TACO/data --output-dir datasets/taco_cropped
  python prepare_dataset.py --sources datasets/kaggle datasets/taco_cropped ...
Dùng --list-categories để xem tên nhóm thật trong tệp annotations rồi chỉnh quy tắc nếu cần.
"""

from __future__ import annotations

import argparse
import json
from collections import Counter
from pathlib import Path

from PIL import Image, ImageOps

# Quy tắc theo từ khóa (không phân biệt hoa thường), kiểm tra theo thứ tự: khớp đầu tiên thắng.
KEYWORD_RULES: list[tuple[str, tuple[str, ...]]] = [
    ("battery", ("battery",)),
    ("organic", ("food waste",)),
    ("glass", ("glass",)),
    ("metal", ("aluminium", "aluminum", "can", "metal", "pop tab", "aerosol", "scrap")),
    ("paper", ("paper", "carton", "cardboard", "magazine", "toilet tube", "pizza box", "normal paper")),
    ("plastic", ("plastic", "bottle", "straw", "tupperware", "spread tub", "six pack", "film",
                 "carrier bag", "polypropylene", "crisp packet", "squeezable", "lid", "blister")),
    # Rác sinh hoạt khác / không tái chế
    ("general", ("tissue", "foam", "styrofoam", "cigarette", "shoe", "rope", "garbage bag",
                 "unlabeled", "wrapping", "disposable", "cup", "glove", "utensil")),
]


def map_category(name: str) -> str | None:
    low = name.lower()
    # Ngoại lệ: cốc/hộp giấy → paper, cốc/hộp xốp → general (xốp nằm trong general)
    if "paper cup" in low or "paper bag" in low:
        return "paper"
    for cls, words in KEYWORD_RULES:
        if any(w in low for w in words):
            return cls
    return None


def main() -> None:
    import sys
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--taco-dir", type=Path, required=True,
                    help="Thư mục chứa annotations.json và các thư mục batch_*/")
    ap.add_argument("--output-dir", type=Path, default=Path("datasets/taco_cropped"))
    ap.add_argument("--margin", type=float, default=0.10, help="Lề thêm quanh bbox (tỷ lệ cạnh)")
    ap.add_argument("--min-size", type=int, default=48, help="Bỏ bbox có cạnh ngắn hơn số pixel này")
    ap.add_argument("--list-categories", action="store_true")
    args = ap.parse_args()

    ann_path = args.taco_dir / "annotations.json"
    data = json.loads(ann_path.read_text(encoding="utf-8"))
    cats = {c["id"]: c["name"] for c in data["categories"]}

    if args.list_categories:
        for cid, name in sorted(cats.items()):
            print(f"{cid:>3}  {name:<30} -> {map_category(name)}")
        return

    images = {im["id"]: im for im in data["images"]}
    saved: Counter[str] = Counter()
    unmapped: Counter[str] = Counter()
    small = missing = 0

    for ann in data["annotations"]:
        name = cats[ann["category_id"]]
        cls = map_category(name)
        if cls is None:
            unmapped[name] += 1
            continue
        im = images[ann["image_id"]]
        path = args.taco_dir / im["file_name"]
        if not path.is_file():
            missing += 1
            continue
        x, y, w, h = ann["bbox"]
        if min(w, h) < args.min_size:
            small += 1
            continue
        with Image.open(path) as img:
            img = ImageOps.exif_transpose(img).convert("RGB")  # TACO có ảnh kèm EXIF xoay
            mx, my = w * args.margin, h * args.margin
            box = (max(0, int(x - mx)), max(0, int(y - my)),
                   min(img.width, int(x + w + mx)), min(img.height, int(y + h + my)))
            out = args.output_dir / cls
            out.mkdir(parents=True, exist_ok=True)
            img.crop(box).save(out / f"taco_{ann['image_id']}_{ann['id']}.jpg", quality=92)
        saved[cls] += 1

    print("Đã cắt:", dict(saved))
    print(f"Bỏ qua: {small} bbox quá nhỏ, {missing} ảnh không tìm thấy.")
    if unmapped:
        print(f"[LƯU Ý] Nhóm chưa có quy tắc ánh xạ: {dict(unmapped)}")


if __name__ == "__main__":
    main()
