#!/usr/bin/env python3
"""
Gom và ánh xạ các bộ dữ liệu rác công khai dạng thư mục theo lớp (Kaggle Garbage v1/v2, TrashNet, TrashBox,
RealWaste, E-Waste...) về đúng các thư mục chuẩn của EcoSnap:
  plastic, paper, metal, glass, organic, battery, electronics, general, textile, not_waste
đồng thời chia sẵn 3 tập (mặc định 80% / 10% / 10%):
  train/ để học, val/ để chọn epoch tốt nhất, test/ chỉ để chấm điểm một lần sau khi train xong.

TACO dùng annotation COCO nên phải chạy taco_to_folders.py trước rồi đưa kết quả vào --sources.
Mọi ảnh được ghi lại thành JPEG RGB (cạnh dài tối đa --max-side): bộ dữ liệu cào từ web hay có tệp hỏng hoặc
WebP đội lốt .jpg, TensorFlow gặp là dừng giữa chừng.
"""

from __future__ import annotations

import argparse
import hashlib
import random
import re
import shutil
import sys
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image, ImageOps

from attach_metadata import CANONICAL_CLASSES

# Ánh xạ tên thư mục phổ biến của các dataset công khai sang nhãn chuẩn EcoSnap
FOLDER_TO_ECOSNAP_CLASS: dict[str, str] = {
    "plastic": "plastic",
    "plastics": "plastic",
    "paper": "paper",
    "cardboard": "paper",
    "carton": "paper",
    "metal": "metal",
    "cans": "metal",
    "aluminum": "metal",
    "glass": "glass",
    "brown-glass": "glass",
    "green-glass": "glass",
    "white-glass": "glass",
    "brown_glass": "glass",
    "green_glass": "glass",
    "white_glass": "glass",
    "organic": "organic",
    "biological": "organic",
    "food": "organic",
    "food_waste": "organic",
    "compost": "organic",
    "food organics": "organic",  # RealWaste
    "vegetation": "organic",  # RealWaste
    "battery": "battery",
    "batteries": "battery",
    "hazardous": "battery",
    "medicines": "battery",  # TrashBox: lớp này là "Rác nguy hại / Pin" trong DB
    "syringe": "battery",  # TrashBox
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
    # rác sinh hoạt khác / không tái chế
    "general": "general",
    "trash": "general",
    "other": "general",
    "miscellaneous trash": "general",  # RealWaste
    "gloves": "general",  # TrashBox
    "masks": "general",  # TrashBox: DB xếp khẩu trang vào rác sinh hoạt khác
    "cigarette butt": "general",  # TrashBox để trong plastic/, TACO cũng xếp thuốc lá vào general
    # quần áo, giày dép (chỉ có trong model, không có trong DB)
    "clothes": "textile",
    "shoes": "textile",
    "textile": "textile",
    "textile trash": "textile",  # RealWaste
    # nhận cả thư mục con, xem folder_class
    "not_waste": "not_waste",
}

IMAGE_EXTENSIONS: set[str] = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


# Hai ảnh lệch không quá ngần này bit dHash được coi là gần trùng và luôn nằm cùng một tập train/val/test
NEAR_DUP_BITS = 3

Item = tuple[Path, str]  # (đường dẫn ảnh, tên nguồn)


def to_rgb(im: Image.Image) -> Image.Image:
    """Xoay theo EXIF và về RGB; vùng trong suốt thành nền trắng thay vì đen."""
    im = ImageOps.exif_transpose(im)
    if im.mode in ("RGBA", "LA", "PA") or "transparency" in im.info:
        im = im.convert("RGBA")
        white = Image.new("RGBA", im.size, (255, 255, 255, 255))
        return Image.alpha_composite(white, im).convert("RGB")
    return im.convert("RGB")


def fingerprint(path: Path) -> tuple[str, int] | None:
    """(SHA-256 của tệp, difference hash 64 bit); None nếu ảnh hỏng."""
    try:
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        with Image.open(path) as im:
            im.draft("L", (256, 256))  # JPEG: giải mã thu nhỏ cho nhanh
            px = im.convert("L").resize((9, 8)).tobytes()
    except Exception:
        return None
    bits = 0
    for r in range(8):
        for c in range(8):
            bits = bits << 1 | (px[r * 9 + c] > px[r * 9 + c + 1])
    return digest, bits


def write_jpeg(src: Path, dst: Path, max_side: int) -> bool:
    try:
        with Image.open(src) as im:
            im.draft("RGB", (max_side, max_side))
            out = to_rgb(im)
            out.thumbnail((max_side, max_side))
            out.save(dst, "JPEG", quality=92)
        return True
    except Exception:  # header đọc được nhưng phần thân bị hỏng
        dst.unlink(missing_ok=True)
        return False


def folder_class(path: Path, src_root: Path) -> str | None:
    """Lớp EcoSnap theo tên thư mục, ưu tiên thư mục gần ảnh nhất rồi mới tới thư mục cha
    (TrashBox: metal/beverage cans -> metal). Mọi ảnh nằm trong `not_waste/` đều là not_waste."""
    parents = [p.strip().lower() for p in path.relative_to(src_root.parent).parts[:-1]]
    if "not_waste" in parents:
        return "not_waste"
    # Tên thư mục gốc chỉ được xét khi ảnh nằm ngay trong nó
    for name in reversed(parents[1:] or parents):
        if name in FOLDER_TO_ECOSNAP_CLASS:
            return FOLDER_TO_ECOSNAP_CLASS[name]
    return None


def collect_mapped_images(
    source_dirs: list[Path],
    near_dedup: bool = True,
    folder_caps: dict[str, int] | None = None,
    seed: int = 42,
) -> tuple[dict[str, list[Item]], dict[Path, int]]:
    """Trả về ảnh theo lớp và dHash của từng ảnh."""
    buckets: dict[str, list[Item]] = {cls: [] for cls in CANONICAL_CLASSES}
    hashes: dict[Path, int] = {}
    seen: set[str] = set()
    skipped_folders: Counter[str] = Counter()
    exact_dups = near_dups = broken = 0

    for src_root in source_dirs:
        if not src_root.exists():
            raise FileNotFoundError(f"Không tìm thấy thư mục nguồn: {src_root}")
        mapped: list[tuple[Path, str]] = []
        for path in sorted(src_root.rglob("*")):
            if path.suffix.lower() not in IMAGE_EXTENSIONS or not path.is_file():
                continue
            target_cls = folder_class(path, src_root)
            if target_cls is None:
                skipped_folders[f"{src_root.name}/{path.parent.name}"] += 1
            else:
                mapped.append((path, target_cls))

        with ThreadPoolExecutor() as pool:
            prints = list(pool.map(fingerprint, [p for p, _ in mapped]))
        for (path, target_cls), fp in zip(mapped, prints):
            if fp is None:
                broken += 1
                continue
            digest, bits = fp
            if digest in seen:
                exact_dups += 1
                continue
            seen.add(digest)
            if near_dedup:
                key = f"{target_cls}:{bits:016x}"
                if key in seen:
                    near_dups += 1
                    continue
                seen.add(key)
            hashes[path] = bits
            buckets[target_cls].append((path, src_root.name))

    print(f"[DEDUP] Đã loại {exact_dups} ảnh trùng y hệt, {near_dups} ảnh trùng perceptual hash, {broken} ảnh hỏng.")
    if skipped_folders:
        print(f"[LƯU Ý] Đã bỏ qua các thư mục chưa có quy tắc ánh xạ: {dict(skipped_folders)}")

    rng = random.Random(seed)
    for folder, cap in (folder_caps or {}).items():
        for cls, items in buckets.items():
            hit = [it for it in items if it[0].parent.name.strip().lower() == folder]
            if len(hit) > cap:
                drop = set(rng.sample(hit, len(hit) - cap))
                buckets[cls] = [it for it in items if it not in drop]
                print(f"[GIỚI HẠN] Thư mục '{folder}': giữ {cap}/{len(hit)} ảnh.")
    return buckets, hashes


def split_groups(items: list[Item], hashes: dict[Path, int]) -> list[list[Item]]:
    """Gom các ảnh phải nằm cùng một tập train/val/test: crop từ cùng một ảnh TACO (taco_<image_id>_<ann_id>),
    hoặc gần trùng nhau (các bộ công khai chép ảnh của nhau rồi đổi kích thước)."""
    parent = list(range(len(items)))

    def find(i: int) -> int:
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    taco: dict[str, int] = {}
    for i, (path, _) in enumerate(items):
        m = re.match(r"^(taco_\d+)_\d+", path.stem)
        if m:
            parent[find(i)] = find(taco.setdefault(m.group(1), i))

    # Lệch <= 3 bit thì ít nhất 1 trong 4 đoạn 16 bit phải giống hệt, nên chỉ cần so trong cùng đoạn
    values = [hashes[path] for path, _ in items]
    for shift in (0, 16, 32, 48):
        band: dict[int, list[int]] = {}
        for i, v in enumerate(values):
            band.setdefault(v >> shift & 0xFFFF, []).append(i)
        for members in band.values():
            for a, i in enumerate(members):
                for j in members[a + 1:]:
                    if (values[i] ^ values[j]).bit_count() <= NEAR_DUP_BITS:
                        parent[find(i)] = find(j)

    groups: dict[int, list[Item]] = {}
    for i, it in enumerate(items):
        groups.setdefault(find(i), []).append(it)
    return list(groups.values())


def parse_folder_cap(text: str) -> tuple[str, int]:
    name, sep, cap = text.rpartition("=")
    if not sep or not name.strip() or not cap.isdigit():
        raise argparse.ArgumentTypeError(f"'{text}' phải có dạng TEN_THU_MUC=SO, ví dụ clothes=3000")
    return name.strip().lower(), int(cap)


def main() -> None:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(
        description="Chuẩn bị dữ liệu ImageFolder (train/val/test) cho EcoSnap MobileNetV3."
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
        help="Thư mục đích chứa train/, val/ và test/",
    )
    parser.add_argument("--val-ratio", type=float, default=0.1, help="Tỷ lệ tập validation")
    parser.add_argument("--test-ratio", type=float, default=0.1, help="Tỷ lệ tập test")
    parser.add_argument(
        "--max-per-class",
        type=int,
        default=0,
        help="Giới hạn số ảnh tối đa mỗi lớp để cân bằng (0 = không giới hạn)",
    )
    parser.add_argument(
        "--folder-cap",
        type=parse_folder_cap,
        nargs="+",
        default=[],
        metavar="TEN=SO",
        help="Giới hạn riêng từng thư mục gốc (VD: clothes=3000 shoes=1500 để lớp textile không lấn át các lớp khác)",
    )
    parser.add_argument("--max-side", type=int, default=512, help="Cạnh dài tối đa của ảnh ghi ra (pixel)")
    parser.add_argument("--no-near-dedup", action="store_true", help="Tắt loại ảnh gần trùng bằng perceptual hash")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    if args.val_ratio <= 0 or args.test_ratio <= 0 or args.val_ratio + args.test_ratio > 0.5:
        parser.error("--val-ratio và --test-ratio phải lớn hơn 0 và cộng lại không quá 0.5")

    out_root = args.output_dir.resolve()
    for src in args.sources:
        if out_root == src.resolve() or out_root in src.resolve().parents or src.resolve() in out_root.parents:
            parser.error(f"--output-dir không được trùng hoặc lồng với nguồn {src}")
    names = [src.name for src in args.sources]
    if len(set(names)) != len(names):
        parser.error(f"Các thư mục --sources phải khác tên nhau: {names}")

    rng = random.Random(args.seed)
    buckets, hashes = collect_mapped_images(
        args.sources, near_dedup=not args.no_near_dedup, folder_caps=dict(args.folder_cap), seed=args.seed
    )

    for split in ("train", "val", "test"):
        # Xóa kết quả lần chạy trước, nếu không ảnh cũ sẽ lẫn vào (có thể từ val cũ sang train mới)
        shutil.rmtree(args.output_dir / split, ignore_errors=True)
        for cls in CANONICAL_CLASSES:
            (args.output_dir / split / cls).mkdir(parents=True)

    by_source: dict[str, Counter[str]] = {cls: Counter() for cls in CANONICAL_CLASSES}
    print("\nThống kê phân bổ dữ liệu EcoSnap:")
    print(f"{'Nhãn':<14} {'Tổng':>8} {'Train':>8} {'Val':>8} {'Test':>8}")
    print("-" * 51)
    for cls in CANONICAL_CLASSES:
        items = list(buckets[cls])
        rng.shuffle(items)
        if args.max_per_class > 0:
            items = items[: args.max_per_class]

        quota = {
            split: max(1, int(len(items) * ratio)) if len(items) >= 5 else 0
            for split, ratio in (("val", args.val_ratio), ("test", args.test_ratio))
        }
        group_list = split_groups(items, hashes)
        rng.shuffle(group_list)
        picked: dict[str, list[Item]] = {"train": [], "val": [], "test": []}
        for g in group_list:
            # Nhóm quá lớn so với chỗ còn lại thì để train, tránh val/test bị một cụm ảnh giống nhau chiếm hết
            split = next((s for s in quota if len(picked[s]) + len(g) <= quota[s]), "train")
            picked[split].extend(g)

        written: dict[str, int] = {}
        for split, chosen in picked.items():
            # Tên tệp giữ tên nguồn để sau này đo được độ chính xác theo từng bộ dữ liệu
            jobs = [
                (src, args.output_dir / split / cls / f"{cls}_{split}_{source}_{idx:05d}.jpg")
                for idx, (src, source) in enumerate(chosen)
            ]
            with ThreadPoolExecutor() as pool:
                done = list(pool.map(lambda job: write_jpeg(*job, args.max_side), jobs))
            written[split] = sum(done)
            by_source[cls].update(source for (_, source), ok in zip(chosen, done) if ok)
            if not all(done):
                print(f"  [LƯU Ý] {cls}/{split}: bỏ {len(done) - sum(done)} ảnh hỏng khi ghi.")

        print(f"{cls:<14} {sum(written.values()):>8} {written['train']:>8} {written['val']:>8} {written['test']:>8}")
        if written["train"] == 0:
            print(f"  [CẢNH BÁO] Lớp '{cls}' đang trống! Hãy bổ sung thêm ảnh cho lớp này trước khi train.")

    print("\nSố ảnh mỗi lớp theo nguồn:")
    for cls in CANONICAL_CLASSES:
        print(f"{cls:<14} " + ", ".join(f"{n}={c}" for n, c in by_source[cls].most_common()))
    for name in names:
        if not any(name in c for c in by_source.values()):
            print(f"[CẢNH BÁO] Nguồn '{name}' không đóng góp ảnh nào: kiểm tra đường dẫn và tên thư mục.")

    print(f"\n[HOÀN TẤT] Dữ liệu đã sẵn sàng tại: {args.output_dir.resolve()}")


if __name__ == "__main__":
    main()
