#!/usr/bin/env python3
"""
Huấn luyện MobileNetV3 (Small / Large) cho 8 nhóm rác EcoSnap và hai lớp textile, not_waste, hỗ trợ trộn trực tiếp
gói `.zip` Active Learning xuất từ Backend (`GET /api/v1/admin/dataset/export`),
lượng tử hóa TFLite (float16 / dynamic / int8) và nhúng TFLite Model Metadata chuẩn MediaPipe.

Lưu ý quan trọng về tiền xử lý:
- Khởi tạo Keras `MobileNetV3Small/Large` với `include_preprocessing=False` (nhận [-1.0, 1.0]).
- TFLite Metadata được ghi `mean=[127.5, 127.5, 127.5], std=[127.5, 127.5, 127.5]`.
-> MediaPipe ImageClassifier tự động chuẩn hóa ảnh camera uint8 [0..255] về [-1.0, 1.0] đúng 1 lần duy nhất.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import numpy as np
import tensorflow as tf
from sklearn.metrics import classification_report, confusion_matrix

from attach_metadata import (
    CANONICAL_CLASSES,
    sha256_file,
)

HERE = Path(__file__).resolve().parent


def mp_python() -> str:
    """Python dùng để chạy MediaPipe (metadata + đánh giá TFLite). Đặt ECOSNAP_MP_PYTHON khi Python chính
    không cài được mediapipe 0.10.x (ví dụ Colab Python 3.13)."""
    return os.environ.get("ECOSNAP_MP_PYTHON") or sys.executable

IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


def merge_training_workspace(
    train_dir: Path,
    feedback_zip: Path | None,
    feedback_oversample: int,
    workspace_train_dir: Path,
    holdout_dir: Path | None = None,
    holdout_percent: int = 20,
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
            for cls in CANONICAL_CLASSES:
                fb_cls_dir = extract_root / cls
                if not fb_cls_dir.is_dir():
                    continue
                for img in fb_cls_dir.iterdir():
                    if not img.is_file() or img.suffix.lower() not in IMAGE_EXTENSIONS:
                        continue
                    bucket = int(hashlib.sha1(img.name.encode("utf-8")).hexdigest(), 16) % 100
                    if holdout_dir is not None and bucket < holdout_percent:
                        shutil.copy2(img, holdout_dir / cls / f"rw_{img.name}")
                        held += 1
                        continue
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


def compute_class_weights(counts: dict[str, int]) -> dict[int, float]:
    total = sum(counts.values())
    n_classes = len(CANONICAL_CLASSES)
    weights: dict[int, float] = {}
    for idx, cls in enumerate(CANONICAL_CLASSES):
        raw_w = total / (n_classes * max(1, counts[cls]))
        # Giới hạn biên độ để tránh mất ổn định gradient khi một lớp có ít mẫu
        weights[idx] = float(np.clip(raw_w, 0.5, 3.5))
    return weights


def random_crop_and_color(images: tf.Tensor, output_size: int) -> tf.Tensor:
    """Cắt ngẫu nhiên 35-100% diện tích ảnh và đổi độ sáng, tương phản, độ đậm màu; mỗi ảnh một mức riêng.

    Mô phỏng ảnh người dùng chụp: vật bị cắt mất một phần, ở gần hoặc lệch tâm, thiếu sáng, ám màu.
    """
    n = tf.shape(images)[0]
    area = tf.random.uniform([n], 0.35, 1.0)
    ratio = tf.exp(tf.random.uniform([n], tf.math.log(3 / 4), tf.math.log(4 / 3)))
    h = tf.minimum(tf.sqrt(area / ratio), 1.0)
    w = tf.minimum(tf.sqrt(area * ratio), 1.0)
    y = tf.random.uniform([n]) * (1.0 - h)
    x = tf.random.uniform([n]) * (1.0 - w)
    out = tf.image.crop_and_resize(
        images, tf.stack([y, x, y + h, x + w], axis=1), tf.range(n), (output_size, output_size)
    )

    def factor(spread: float) -> tf.Tensor:
        return tf.random.uniform([n, 1, 1, 1], 1.0 - spread, 1.0 + spread)

    out *= factor(0.35)
    mean = tf.reduce_mean(out, axis=[1, 2, 3], keepdims=True)
    out = (out - mean) * factor(0.3) + mean
    gray = tf.image.rgb_to_grayscale(out)
    out = (out - gray) * factor(0.3) + gray
    return tf.clip_by_value(out, 0.0, 255.0)


def build_datasets(
    train_dir: Path,
    val_dir: Path,
    input_size: int,
    batch_size: int,
    seed: int,
) -> tuple[tf.data.Dataset, tf.data.Dataset]:
    # Nạp lớn hơn đầu vào của model để phần bị cắt ra vẫn còn nét
    load_size = round(input_size * 1.25)
    train_ds = tf.keras.utils.image_dataset_from_directory(
        train_dir,
        labels="inferred",
        label_mode="int",
        class_names=CANONICAL_CLASSES,
        image_size=(load_size, load_size),
        batch_size=batch_size,
        shuffle=True,
        seed=seed,
    )
    val_ds = tf.keras.utils.image_dataset_from_directory(
        val_dir,
        labels="inferred",
        label_mode="int",
        class_names=CANONICAL_CLASSES,
        image_size=(input_size, input_size),
        batch_size=batch_size,
        shuffle=False,
    )

    flip_rotate = tf.keras.Sequential(
        [
            tf.keras.layers.RandomFlip("horizontal"),
            tf.keras.layers.RandomRotation(0.08),
        ],
        name="flip_rotate",
    )

    def preprocess_train(images: tf.Tensor, labels: tf.Tensor) -> tuple[tf.Tensor, tf.Tensor]:
        augmented = random_crop_and_color(flip_rotate(images, training=True), input_size)
        return (augmented - 127.5) / 127.5, labels

    def preprocess_val(images: tf.Tensor, labels: tf.Tensor) -> tuple[tf.Tensor, tf.Tensor]:
        normalized = (tf.cast(images, tf.float32) - 127.5) / 127.5
        return normalized, labels

    autotune = tf.data.AUTOTUNE
    return (
        train_ds.map(preprocess_train, num_parallel_calls=autotune).prefetch(autotune),
        val_ds.map(preprocess_val, num_parallel_calls=autotune).prefetch(autotune),
    )


def build_mobilenetv3_model(
    variant: str,
    input_size: int,
    num_classes: int,
    dropout: float = 0.25,
) -> tuple[tf.keras.Model, tf.keras.Model]:
    backbone_cls = (
        tf.keras.applications.MobileNetV3Large
        if variant == "large"
        else tf.keras.applications.MobileNetV3Small
    )
    backbone = backbone_cls(
        input_shape=(input_size, input_size, 3),
        include_top=False,
        weights="imagenet",
        include_preprocessing=False,
        minimalistic=False,
    )
    backbone.trainable = False

    inputs = tf.keras.Input(shape=(input_size, input_size, 3), name="image_minus1_to_1")
    x = backbone(inputs, training=False)
    x = tf.keras.layers.GlobalAveragePooling2D(name="avg_pool")(x)
    x = tf.keras.layers.Dropout(dropout, name="top_dropout")(x)
    outputs = tf.keras.layers.Dense(num_classes, activation="softmax", name="probabilities")(x)
    model = tf.keras.Model(inputs=inputs, outputs=outputs, name=f"ecosnap_mobilenetv3_{variant}")
    return model, backbone


def unfreeze_backbone(backbone: tf.keras.Model, last_n: int = 0) -> None:
    """Mở khóa last_n tầng cuối của MobileNetV3 (0 = toàn bộ), giữ nguyên BatchNormalization ở chế độ đóng băng."""
    backbone.trainable = True
    frozen_until = len(backbone.layers) - last_n if last_n > 0 else 0
    for i, layer in enumerate(backbone.layers):
        if i < frozen_until or isinstance(layer, tf.keras.layers.BatchNormalization):
            layer.trainable = False


def convert_to_tflite(
    model: tf.keras.Model,
    quantization: str,
    representative_ds: tf.data.Dataset | None,
) -> bytes:
    with tempfile.TemporaryDirectory() as saved_dir:
        if hasattr(model, "export"):
            model.export(saved_dir)
            converter = tf.lite.TFLiteConverter.from_saved_model(saved_dir)
        else:
            converter = tf.lite.TFLiteConverter.from_keras_model(model)

        if quantization == "float16":
            converter.optimizations = [tf.lite.Optimize.DEFAULT]
            converter.target_spec.supported_types = [tf.float16]
        elif quantization == "dynamic":
            converter.optimizations = [tf.lite.Optimize.DEFAULT]
        elif quantization == "int8":
            if representative_ds is None:
                raise ValueError("Chế độ int8 cần representative_ds để hiệu chuẩn.")
            converter.optimizations = [tf.lite.Optimize.DEFAULT]

            def rep_data_gen():
                for batch_imgs, _ in representative_ds.take(40):
                    for single in batch_imgs:
                        yield [tf.expand_dims(single, axis=0)]

            converter.representative_dataset = rep_data_gen
        return converter.convert()


def predict_arrays(model: tf.keras.Model, ds: tf.data.Dataset) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """Một lần model.predict cho cả tập; trả về (y_true, y_pred, confidence)."""
    y_true = np.concatenate([labels.numpy() for _, labels in ds])
    probs = model.predict(ds.map(lambda x, y: x), verbose=0)
    return y_true, np.argmax(probs, axis=1), np.max(probs, axis=1)


def summarize(y_true: np.ndarray, y_pred: np.ndarray, conf: np.ndarray) -> dict:
    correct = y_true == y_pred
    high = conf >= 0.85
    return {
        "samples": int(len(y_true)),
        "accuracy": round(float(np.mean(correct)), 4) if len(y_true) else None,
        "mean_confidence_correct": round(float(np.mean(conf[correct])) if np.any(correct) else 0.0, 4),
        "mean_confidence_wrong": round(float(np.mean(conf[~correct])) if np.any(~correct) else 0.0, 4),
        "reward_threshold_85_coverage": round(float(np.mean(high)), 4) if len(y_true) else None,
        # Độ chính xác của các dự đoán có conf >= 0.85 (quan trọng vì gắn với điểm thưởng)
        "reward_threshold_85_precision": round(float(np.mean(correct[high])), 4) if np.any(high) else None,
    }


def dir_fingerprint(root: Path) -> str:
    """Hash NỘI DUNG toàn bộ ảnh val (theo lớp + hash từng ảnh) để nhận ra tập val đã đổi."""
    h = hashlib.sha256()
    entries = []
    for p in root.rglob("*"):
        if p.is_file() and p.suffix.lower() in IMAGE_EXTENSIONS:
            entries.append((p.parent.name, hashlib.sha256(p.read_bytes()).hexdigest()))
    for cls, digest in sorted(entries):
        h.update(f"{cls}:{digest}\n".encode("utf-8"))
    return h.hexdigest()[:16]


def evaluate_test(model: tf.keras.Model, test_dir: Path, input_size: int, batch_size: int) -> dict:
    """Chấm điểm trên tập test: tập này không tham gia train, cũng không dùng để chọn epoch."""
    ds = tf.keras.utils.image_dataset_from_directory(
        test_dir, labels="inferred", label_mode="int", class_names=CANONICAL_CLASSES,
        image_size=(input_size, input_size), batch_size=batch_size, shuffle=False,
    )
    names = [Path(p).name for p in ds.file_paths]  # .map() làm mất file_paths
    y_true, y_pred, conf = predict_arrays(model, ds.map(lambda x, y: ((x - 127.5) / 127.5, y)))
    labels_all = list(range(len(CANONICAL_CLASSES)))
    report = classification_report(
        y_true, y_pred, labels=labels_all, target_names=CANONICAL_CLASSES, output_dict=True, zero_division=0
    )
    # prepare_dataset.py đặt tên <lớp>_test_<nguồn>_<số>.jpg
    sources = np.array([m.group(1) if (m := re.search(r"_test_(.+)_\d+\.\w+$", n)) else "?" for n in names])
    return {
        **summarize(y_true, y_pred, conf),
        "macro_f1": round(float(report["macro avg"]["f1-score"]), 4),
        "per_class": {cls: report[cls] for cls in CANONICAL_CLASSES},
        "by_source": {
            str(src): {
                "samples": int(np.sum(sources == src)),
                "accuracy": round(float(np.mean((y_true == y_pred)[sources == src])), 4),
            }
            for src in sorted(set(sources))
        },
        "confusion_matrix": confusion_matrix(y_true, y_pred, labels=labels_all).tolist(),
    }


def evaluate_and_save_metrics(
    model: tf.keras.Model,
    val_ds: tf.data.Dataset,
    output_dir: Path,
    model_version: str,
    val_fingerprint: str = "",
    realworld_ds: tf.data.Dataset | None = None,
) -> dict:
    y_true, y_pred, conf = predict_arrays(model, val_ds)
    labels_all = list(range(len(CANONICAL_CLASSES)))
    report = classification_report(
        y_true,
        y_pred,
        labels=labels_all,
        target_names=CANONICAL_CLASSES,
        output_dict=True,
        zero_division=0,
    )
    cm = confusion_matrix(y_true, y_pred, labels=labels_all).tolist()
    summary = summarize(y_true, y_pred, conf)

    metrics = {
        "model_version": model_version,
        "classes": CANONICAL_CLASSES,
        "val_fingerprint": val_fingerprint,
        "val_samples": summary["samples"],
        "val_accuracy": summary["accuracy"],
        "mean_confidence_correct": summary["mean_confidence_correct"],
        "mean_confidence_wrong": summary["mean_confidence_wrong"],
        "reward_threshold_85_coverage": summary["reward_threshold_85_coverage"],
        "reward_threshold_85_precision": summary["reward_threshold_85_precision"],
        "per_class": {cls: report[cls] for cls in CANONICAL_CLASSES},
        "confusion_matrix": cm,
    }
    if realworld_ds is not None:
        rt, rp, rc = predict_arrays(model, realworld_ds)
        metrics["realworld_val"] = summarize(rt, rp, rc)
        print(f"[REAL-WORLD VAL] {metrics['realworld_val']}")
    else:
        metrics["realworld_val"] = None
        print("[REAL-WORLD VAL] Chưa có đủ ảnh feedback để tách tập đo thực tế.")
    metrics_path = output_dir / "metrics.json"
    metrics_path.write_text(json.dumps(metrics, indent=2, ensure_ascii=False), encoding="utf-8")
    print(
        f"[METRICS] Val Accuracy = {metrics['val_accuracy']*100:.2f}% · "
        f"precision@0.85 = {metrics['reward_threshold_85_precision']} · Lưu chi tiết tại {metrics_path}"
    )
    return metrics


def parity_check(
    model: tf.keras.Model, tflite_path: Path, val_dir: Path, input_size: int, limit: int = 2000
) -> dict:
    """So Keras và TFLite (qua MediaPipe, đúng đường chạy Android) trên CÙNG một tập ảnh val."""
    files: list[tuple[Path, int]] = []
    for idx, cls in enumerate(CANONICAL_CLASSES):
        for img in sorted((val_dir / cls).glob("*")):
            if img.is_file() and img.suffix.lower() in IMAGE_EXTENSIONS:
                files.append((img, idx))
    if len(files) > limit:
        pick = np.random.default_rng(0).choice(len(files), limit, replace=False)
        files = [files[i] for i in sorted(pick)]

    def load(path: Path) -> np.ndarray:
        raw = tf.io.read_file(str(path))
        img = tf.io.decode_image(raw, channels=3, expand_animations=False)
        img = tf.image.resize(img, (input_size, input_size))
        return (img.numpy() - 127.5) / 127.5

    keras_pred: list[int] = []
    for i in range(0, len(files), 64):
        batch = np.stack([load(p) for p, _ in files[i : i + 64]])
        keras_pred.extend(np.argmax(model.predict(batch, verbose=0), axis=1).tolist())

    with tempfile.TemporaryDirectory() as tmp:
        files_json, out_json = Path(tmp) / "files.json", Path(tmp) / "out.json"
        files_json.write_text(json.dumps([str(p) for p, _ in files]), encoding="utf-8")
        subprocess.run(
            [mp_python(), str(HERE / "mp_eval.py"), "--tflite", str(tflite_path),
             "--files-json", str(files_json), "--out", str(out_json)],
            check=True,
        )
        tfl_pred = [CANONICAL_CLASSES.index(n) for n in json.loads(out_json.read_text(encoding="utf-8"))]

    y = np.array([lbl for _, lbl in files])
    kp, tp = np.array(keras_pred), np.array(tfl_pred)
    return {
        "samples": len(files),
        "keras_accuracy": round(float(np.mean(kp == y)), 4),
        "tflite_accuracy": round(float(np.mean(tp == y)), 4),
        "top1_agreement": round(float(np.mean(kp == tp)), 4),
    }


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Huấn luyện MobileNetV3 phân loại rác EcoSnap và xuất TFLite kèm Metadata chuẩn MediaPipe."
    )
    parser.add_argument(
        "--data-dir",
        type=Path,
        required=True,
        help="Thư mục dữ liệu chứa hai thư mục con train/ và val/ (mỗi bên đủ các lớp chuẩn)",
    )
    parser.add_argument(
        "--feedback-zip",
        type=Path,
        default=None,
        help="Tệp .zip xuất từ GET /api/v1/admin/dataset/export để fine-tune Active Learning",
    )
    parser.add_argument("--feedback-oversample", type=int, default=2)
    parser.add_argument("--variant", choices=["small", "large"], default="large")
    parser.add_argument("--input-size", type=int, default=224)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--head-epochs", type=int, default=8)
    parser.add_argument("--finetune-epochs", type=int, default=30)
    parser.add_argument("--unfreeze-layers", type=int, default=0,
                        help="Số tầng cuối của backbone được fine-tune ở pha 2 (0 = toàn bộ)")
    parser.add_argument("--checkpoint", type=Path, default=None,
                        help="Ghi trọng số tốt nhất của pha 2 ra tệp .weights.h5 sau mỗi epoch có cải thiện (nên để trên Drive). "
                             "Mất kết nối thì chạy lại với --init-weights TỆP_NÀY --head-epochs 0")
    parser.add_argument(
        "--quantization",
        choices=["float16", "dynamic", "int8", "none"],
        default="float16",
    )
    parser.add_argument("--model-version", type=str, default="mobilenetv3_v1.0.0")
    parser.add_argument("--output-dir", type=Path, default=Path("outputs"))
    parser.add_argument(
        "--copy-to-android",
        action="store_true",
        help="Tự động chép tệp .tflite hoàn chỉnh vào android-app/app/src/main/assets/waste_classifier.tflite",
    )
    parser.add_argument(
        "--max-tflite-gap",
        type=float,
        default=0.01,
        help="Dừng (exit 3) nếu tỷ lệ dự đoán top-1 của Keras và TFLite bất đồng quá mức này",
    )
    parser.add_argument("--feedback-holdout-percent", type=int, default=20,
                        help="%% ảnh feedback tách làm real-world val (không đưa vào train)")
    parser.add_argument("--init-weights", type=Path, default=None,
                        help="Nạp trọng số đã lưu (model.weights.h5). Kèm --head-epochs 0 --finetune-epochs 0 để chỉ đánh giá + xuất lại")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    tf.keras.utils.set_random_seed(args.seed)
    train_src = args.data_dir / "train"
    val_src = args.data_dir / "val"
    if not train_src.is_dir() or not val_src.is_dir():
        raise FileNotFoundError(
            f"{args.data_dir} phải có đủ 2 thư mục con 'train/' và 'val/' (hãy chạy prepare_dataset.py trước)."
        )

    args.output_dir.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp_ws:
        merged_train_dir = Path(tmp_ws) / "train"
        realworld_dir = Path(tmp_ws) / "realworld_val"
        counts = merge_training_workspace(
            train_dir=train_src,
            feedback_zip=args.feedback_zip,
            feedback_oversample=args.feedback_oversample,
            workspace_train_dir=merged_train_dir,
            holdout_dir=realworld_dir,
            holdout_percent=args.feedback_holdout_percent,
        )
        print(f"[DATASET] Số mẫu train mỗi lớp: {counts}")
        class_weights = compute_class_weights(counts)

        train_ds, val_ds = build_datasets(
            train_dir=merged_train_dir,
            val_dir=val_src,
            input_size=args.input_size,
            batch_size=args.batch_size,
            seed=args.seed,
        )

        realworld_ds = None
        if realworld_dir.is_dir() and any(p.is_file() for p in realworld_dir.rglob("*")):
            realworld_ds = tf.keras.utils.image_dataset_from_directory(
                realworld_dir, labels="inferred", label_mode="int", class_names=CANONICAL_CLASSES,
                image_size=(args.input_size, args.input_size), batch_size=args.batch_size, shuffle=False,
            ).map(lambda x, y: ((tf.cast(x, tf.float32) - 127.5) / 127.5, y))

        model, backbone = build_mobilenetv3_model(
            variant=args.variant,
            input_size=args.input_size,
            num_classes=len(CANONICAL_CLASSES),
        )

        if args.init_weights is not None:
            model.load_weights(args.init_weights)

        print(f"\n--- PHA 1: Huấn luyện Classification Head ({args.head_epochs} epochs) ---")
        model.compile(
            optimizer=tf.keras.optimizers.Adam(learning_rate=1e-3),
            loss=tf.keras.losses.SparseCategoricalCrossentropy(),
            metrics=["accuracy"],
        )
        model.fit(
            train_ds,
            validation_data=val_ds,
            epochs=args.head_epochs,
            class_weight=class_weights,
        )

        if args.finetune_epochs > 0:
            print(f"\n--- PHA 2: Fine-tune MobileNetV3 ({args.finetune_epochs} epochs) ---")
            unfreeze_backbone(backbone, last_n=args.unfreeze_layers)
            steps_per_epoch = max(1, sum(counts.values()) // args.batch_size)
            # Tăng dần LR trong epoch đầu để backbone vừa mở khóa không bị xáo trộn đột ngột
            warmup_steps = min(steps_per_epoch, steps_per_epoch * args.finetune_epochs // 2)
            cosine_lr = tf.keras.optimizers.schedules.CosineDecay(
                initial_learning_rate=1e-6,
                warmup_target=1e-4,
                warmup_steps=warmup_steps,
                decay_steps=steps_per_epoch * args.finetune_epochs - warmup_steps,
                alpha=0.05,
            )
            callbacks = [
                tf.keras.callbacks.EarlyStopping(
                    monitor="val_accuracy",
                    patience=6,
                    restore_best_weights=True,
                )
            ]
            if args.checkpoint is not None:
                args.checkpoint.parent.mkdir(parents=True, exist_ok=True)
                callbacks.append(tf.keras.callbacks.ModelCheckpoint(
                    str(args.checkpoint), monitor="val_accuracy", save_best_only=True, save_weights_only=True,
                ))
            model.compile(
                optimizer=tf.keras.optimizers.Adam(learning_rate=cosine_lr),
                loss=tf.keras.losses.SparseCategoricalCrossentropy(),
                metrics=["accuracy"],
            )
            model.fit(
                train_ds,
                validation_data=val_ds,
                epochs=args.finetune_epochs,
                class_weight=class_weights,
                callbacks=callbacks,
            )

        metrics = evaluate_and_save_metrics(
            model, val_ds, args.output_dir, args.model_version,
            val_fingerprint=dir_fingerprint(val_src), realworld_ds=realworld_ds,
        )

        test_src = args.data_dir / "test"
        if test_src.is_dir():
            test = metrics["test"] = evaluate_test(model, test_src, args.input_size, args.batch_size)
            print(f"[TEST] Accuracy = {test['accuracy']:.2%} · macro F1 = {test['macro_f1']:.4f} · "
                  f"precision@0.85 = {test['reward_threshold_85_precision']}")
            for src, r in test["by_source"].items():
                print(f"  {src:<16} {r['accuracy']:.2%} ({r['samples']} ảnh)")
        else:  # tập dữ liệu chia từ trước khi có test/
            metrics["test"] = None
            print(f"[TEST] Không có {test_src}: chạy lại prepare_dataset.py để có tập test.")

        # Lưu trọng số để nếu bước sau lỗi thì khỏi train lại: dùng --init-weights ... --head-epochs 0 --finetune-epochs 0
        model.save_weights(args.output_dir / "model.weights.h5")

        raw_tflite = args.output_dir / f"{args.model_version}_raw.tflite"
        final_tflite = args.output_dir / "waste_classifier.tflite"
        raw_bytes = convert_to_tflite(model, args.quantization, train_ds)
        raw_tflite.write_bytes(raw_bytes)

        # Ghi TFLite Metadata + smoke test MediaPipe (chạy bằng Python có mediapipe 0.10.x)
        subprocess.run(
            [mp_python(), str(HERE / "attach_metadata.py"), "--input", str(raw_tflite),
             "--output", str(final_tflite), "--normalization", "minus_one_to_one",
             "--input-size", str(args.input_size)],
            check=True,
        )

        # Kiểm tra độ khớp Keras <-> TFLite trên đường chạy thật của Android (MediaPipe), cùng tập ảnh
        parity = parity_check(model, final_tflite, val_src, args.input_size)
        metrics["tflite_parity"] = parity
        metrics["tflite_val_accuracy"] = parity["tflite_accuracy"]
        (args.output_dir / "metrics.json").write_text(
            json.dumps(metrics, indent=2, ensure_ascii=False), encoding="utf-8"
        )
        print(f"[PARITY] {parity}")
        if 1.0 - parity["top1_agreement"] > args.max_tflite_gap:
            print(f"[LỖI] Keras và TFLite bất đồng top-1 quá {args.max_tflite_gap:.2%}: "
                  "kiểm tra normalization/quantization. Dừng (exit 3).")
            raise SystemExit(3)

        digest = sha256_file(final_tflite)
        size_mb = final_tflite.stat().st_size / (1024 * 1024)
        print(f"\n[XUẤT TFLITE] {final_tflite.resolve()} ({size_mb:.2f} MB) · SHA-256: {digest}")

        if args.copy_to_android:
            android_asset = (
                Path(__file__).resolve().parent.parent
                / "android-app/app/src/main/assets/waste_classifier.tflite"
            )
            android_asset.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(final_tflite, android_asset)
            print(f"[ANDROID] Đã chép model vào APK assets: {android_asset}")


if __name__ == "__main__":
    main()
