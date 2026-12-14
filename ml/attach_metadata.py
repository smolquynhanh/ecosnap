#!/usr/bin/env python3
"""
Ghi TFLite Model Metadata (NormalizationOptions + nhãn EcoSnap) vào tệp `.tflite`
để chạy trực tiếp với MediaPipe Tasks Vision `ImageClassifier` trên Android,
đồng thời chạy kiểm thử khói (smoke test) và in mã băm SHA-256 phục vụ phát hành OTA.

Ưu tiên sử dụng `mediapipe.tasks.python.metadata.metadata_writers` (chạy tốt trên Python 3.10–3.12 / Colab)
và tự động rơi về `tflite_support.metadata_writers` nếu môi trường chỉ cài `tflite-support`.
"""

from __future__ import annotations

import os

# Colab đặt MPLBACKEND=module://matplotlib_inline..., venv MediaPipe không có gói này nên `import mediapipe` lỗi
os.environ["MPLBACKEND"] = "Agg"

import argparse
import hashlib
import tempfile
from pathlib import Path
from typing import Sequence

CANONICAL_CLASSES: list[str] = [
    "plastic",
    "paper",
    "metal",
    "glass",
    "organic",
    "battery",
    "electronics",
    "general",
    # Không phải rác (người, thú, đồ đạc...). Luôn để cuối để giữ nguyên chỉ số 8 nhóm rác
    "not_waste",
]

NORMALIZATION_PRESETS: dict[str, tuple[list[float], list[float]]] = {
    # Chuẩn mặc định của train_mobilenetv3.py (`include_preprocessing=False`, đầu vào [-1.0, 1.0])
    "minus_one_to_one": ([127.5, 127.5, 127.5], [127.5, 127.5, 127.5]),
    # Mô hình nhận đầu vào [0.0, 1.0]
    "zero_to_one": ([0.0, 0.0, 0.0], [255.0, 255.0, 255.0]),
    # Mô hình Keras MobileNetV3 xuất với `include_preprocessing=True` (đã nhúng Rescaling bên trong graph, nhận [0..255])
    # TUYỆT ĐỐI không dùng mean=127.5/std=127.5 cho loại này để tránh lỗi chuẩn hóa hai lần (double-normalization)!
    "raw_255": ([0.0, 0.0, 0.0], [1.0, 1.0, 1.0]),
}


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest()


def write_classifier_metadata(
    raw_tflite_path: Path,
    output_tflite_path: Path,
    labels: Sequence[str] = CANONICAL_CLASSES,
    normalization: str = "minus_one_to_one",
) -> str:
    if normalization not in NORMALIZATION_PRESETS:
        raise ValueError(
            f"normalization không hợp lệ: {normalization}. Chọn một trong {list(NORMALIZATION_PRESETS)}"
        )

    mean, std = NORMALIZATION_PRESETS[normalization]
    model_buffer = bytearray(raw_tflite_path.read_bytes())
    label_list = [lbl.strip() for lbl in labels if lbl.strip()]
    if label_list != CANONICAL_CLASSES:
        print(
            f"[CẢNH BÁO] Danh sách nhãn ({label_list}) khác thứ tự chuẩn EcoSnap ({CANONICAL_CLASSES})."
        )

    output_tflite_path.parent.mkdir(parents=True, exist_ok=True)

    # Cách 1: Dùng metadata writer tích hợp sẵn trong gói `mediapipe` (tương thích Python 3.10 - 3.12+)
    try:
        from mediapipe.tasks.python.metadata.metadata_writers import (
            image_classifier as mp_ic,
        )
        from mediapipe.tasks.python.metadata.metadata_writers import (
            metadata_writer as mp_mw,
        )

        mp_labels = mp_mw.Labels().add(list(label_list))
        writer = mp_ic.MetadataWriter.create(
            model_buffer=model_buffer,
            input_norm_mean=mean,
            input_norm_std=std,
            labels=mp_labels,
        )
        populated_bytes, metadata_json = writer.populate()
        output_tflite_path.write_bytes(bytes(populated_bytes))
        return metadata_json
    except ImportError:
        pass

    # Cách 2: Dự phòng qua `tflite_support` nếu chạy trên môi trường cũ chỉ cài tflite-support
    try:
        from tflite_support.metadata_writers import image_classifier as tfl_ic
    except ImportError as exc:
        raise RuntimeError(
            "Chưa cài `mediapipe` hoặc `tflite-support`. Hãy chạy: pip install -r ml/requirements.txt"
        ) from exc

    with tempfile.TemporaryDirectory() as tmpdir:
        label_file = Path(tmpdir) / "labels.txt"
        label_file.write_text("\n".join(label_list) + "\n", encoding="utf-8")
        writer = tfl_ic.MetadataWriter.create_for_inference(
            model_buffer,
            mean,
            std,
            [str(label_file)],
        )
        populated_bytes = writer.populate()
        metadata_json = writer.get_metadata_json()
        output_tflite_path.write_bytes(bytes(populated_bytes))
        return metadata_json


def verify_with_mediapipe(tflite_path: Path, input_size: int = 224) -> None:
    """Chạy thử MediaPipe ImageClassifier thật trên ảnh mẫu để chắc chắn Android nạp không lỗi."""
    import mediapipe as mp
    import numpy as np
    from mediapipe.tasks import python as mp_python
    from mediapipe.tasks.python import vision as mp_vision

    base_options = mp_python.BaseOptions(model_asset_path=str(tflite_path))
    options = mp_vision.ImageClassifierOptions(base_options=base_options, max_results=3)
    with mp_vision.ImageClassifier.create_from_options(options) as classifier:
        dummy_rgb = np.full((input_size, input_size, 3), 128, dtype=np.uint8)
        mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=dummy_rgb)
        result = classifier.classify(mp_image)
        categories = result.classifications[0].categories
        if not categories:
            raise RuntimeError("MediaPipe ImageClassifier không trả về category nào!")
        returned = [(c.category_name, round(float(c.score), 4)) for c in categories]
        for name, _ in returned:
            if name not in CANONICAL_CLASSES:
                raise RuntimeError(
                    f"Nhãn trả về '{name}' không nằm trong các nhãn chuẩn: {CANONICAL_CLASSES}"
                )
        print(f"[OK] MediaPipe ImageClassifier smoke test thành công -> Top-3 thử nghiệm: {returned}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Nhúng TFLite Metadata chuẩn MediaPipe cho mô hình phân loại rác EcoSnap."
    )
    parser.add_argument("--input", type=Path, required=True, help="Đường dẫn tệp .tflite thô")
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("../android-app/app/src/main/assets/waste_classifier.tflite"),
        help="Đường dẫn xuất tệp .tflite đã gắn Metadata",
    )
    parser.add_argument(
        "--normalization",
        choices=list(NORMALIZATION_PRESETS.keys()),
        default="minus_one_to_one",
        help="Chế độ chuẩn hóa pixel đầu vào khớp với cách train model",
    )
    parser.add_argument("--input-size", type=int, default=224, help="Kích thước cạnh ảnh đầu vào")
    parser.add_argument("--skip-verify", action="store_true", help="Bỏ qua bước kiểm thử MediaPipe")
    args = parser.parse_args()

    write_classifier_metadata(
        raw_tflite_path=args.input,
        output_tflite_path=args.output,
        labels=CANONICAL_CLASSES,
        normalization=args.normalization,
    )
    if not args.skip_verify:
        verify_with_mediapipe(args.output, input_size=args.input_size)

    digest = sha256_file(args.output)
    size_mb = args.output.stat().st_size / (1024 * 1024)
    print(f"[HOÀN TẤT] Đã lưu: {args.output.resolve()} ({size_mb:.2f} MB)")
    print(f"[SHA-256]  {digest}")
    print(
        "\nLệnh gợi ý phát hành OTA lên Backend (Admin JWT):\n"
        f'  curl -X POST http://localhost:3000/api/v1/admin/models \\\n'
        f'    -H "Authorization: Bearer <ADMIN_JWT>" \\\n'
        f'    -F "version=mobilenetv3_v1.1.0" \\\n'
        f'    -F "architecture=MobileNetV3" \\\n'
        f'    -F "runtime=MediaPipe" \\\n'
        f'    -F "activate=true" \\\n'
        f'    -F "file=@{args.output}"'
    )


if __name__ == "__main__":
    main()
