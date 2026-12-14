#!/usr/bin/env python3
"""Chạy MediaPipe ImageClassifier trên danh sách ảnh, ghi nhãn top-1 ra JSON.

Tách riêng thành script để có thể chạy bằng một Python khác (biến ECOSNAP_MP_PYTHON), vì bản mediapipe
mới (>=1.0) không còn metadata writer và mediapipe 0.10.x chưa có bản cho Python 3.13 (Colab).
"""

from __future__ import annotations

import os

# Colab đặt MPLBACKEND=module://matplotlib_inline..., venv MediaPipe không có gói này nên `import mediapipe` lỗi
os.environ["MPLBACKEND"] = "Agg"

import argparse
import json
from pathlib import Path


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tflite", type=Path, required=True)
    ap.add_argument("--files-json", type=Path, required=True, help="JSON: danh sách đường dẫn ảnh")
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()

    import mediapipe as mp
    from mediapipe.tasks import python as mp_python
    from mediapipe.tasks.python import vision as mp_vision

    files = json.loads(args.files_json.read_text(encoding="utf-8"))
    options = mp_vision.ImageClassifierOptions(
        base_options=mp_python.BaseOptions(model_asset_path=str(args.tflite)), max_results=1
    )
    names: list[str] = []
    with mp_vision.ImageClassifier.create_from_options(options) as clf:
        for f in files:
            top = clf.classify(mp.Image.create_from_file(f)).classifications[0].categories[0]
            names.append(top.category_name)
    args.out.write_text(json.dumps(names), encoding="utf-8")


if __name__ == "__main__":
    main()
