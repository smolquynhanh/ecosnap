#!/usr/bin/env python3
"""
Huấn luyện MobileNetV3 (Small / Large) cho 8 nhóm rác EcoSnap, hỗ trợ trộn trực tiếp
gói `.zip` Active Learning xuất từ Backend (`GET /api/v1/admin/dataset/export`),
lượng tử hóa TFLite (float16 / dynamic / int8) và nhúng TFLite Model Metadata chuẩn MediaPipe.

Lưu ý quan trọng về tiền xử lý:
- Khởi tạo Keras `MobileNetV3Small/Large` với `include_preprocessing=False` (nhận [-1.0, 1.0]).
- TFLite Metadata được ghi `mean=[127.5, 127.5, 127.5], std=[127.5, 127.5, 127.5]`.
-> MediaPipe ImageClassifier tự động chuẩn hóa ảnh camera uint8 [0..255] về [-1.0, 1.0] đúng 1 lần duy nhất.
"""

from __future__ import annotations

import argparse
import json
import shutil
import tempfile
import zipfile
from pathlib import Path

import numpy as np
import tensorflow as tf
from sklearn.metrics import classification_report, confusion_matrix

from attach_metadata import (
    CANONICAL_CLASSES,
    sha256_file,
    verify_with_mediapipe,
    write_classifier_metadata,
)

IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


def merge_training_workspace(
    train_dir: Path,
    feedback_zip: Path | None,
    feedback_oversample: int,
    workspace_train_dir: Path,
) -> dict[str, int]:
    """Gộp tập train gốc với ảnh báo sai đã được Admin duyệt từ gói ZIP Active Learning."""
    counts: dict[str, int] = {cls: 0 for cls in CANONICAL_CLASSES}
    for cls in CANONICAL_CLASSES:
        src_cls = train_dir / cls
        dst_cls = workspace_train_dir / cls
        dst_cls.mkdir(parents=True, exist_ok=True)
        if not src_cls.is_dir():
            raise FileNotFoundError(
                f"Thiếu thư mục lớp '{cls}' trong {train_dir}. Cần đủ 8 lớp: {CANONICAL_CLASSES}"
            )
        for img in src_cls.iterdir():
            if img.is_file() and img.suffix.lower() in IMAGE_EXTENSIONS:
                shutil.copy2(img, dst_cls / f"base_{img.name}")
                counts[cls] += 1

    if feedback_zip is not None:
        if not feedback_zip.is_file():
            raise FileNotFoundError(f"Không tìm thấy gói feedback ZIP: {feedback_zip}")
        added = 0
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
                    for rep in range(max(1, feedback_oversample)):
                        dst_name = f"fb_r{rep}_{img.name}"
                        shutil.copy2(img, workspace_train_dir / cls / dst_name)
                        counts[cls] += 1
                        added += 1
        print(f"[ACTIVE LEARNING] Đã trộn thêm {added} mẫu ảnh thực tế (oversample={feedback_oversample}).")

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


def build_datasets(
    train_dir: Path,
    val_dir: Path,
    input_size: int,
    batch_size: int,
    seed: int,
) -> tuple[tf.data.Dataset, tf.data.Dataset]:
    train_ds = tf.keras.utils.image_dataset_from_directory(
        train_dir,
        labels="inferred",
        label_mode="int",
        class_names=CANONICAL_CLASSES,
        image_size=(input_size, input_size),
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

    augmenter = tf.keras.Sequential(
        [
            tf.keras.layers.RandomFlip("horizontal"),
            tf.keras.layers.RandomRotation(0.08),
            tf.keras.layers.RandomZoom(0.12),
            tf.keras.layers.RandomContrast(0.12),
        ],
        name="data_augmentation",
    )

    def preprocess_train(images: tf.Tensor, labels: tf.Tensor) -> tuple[tf.Tensor, tf.Tensor]:
        augmented = augmenter(images, training=True)
        normalized = (tf.cast(augmented, tf.float32) - 127.5) / 127.5
        return normalized, labels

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


def unfreeze_top_layers(backbone: tf.keras.Model, unfreeze_last_n: int = 45) -> None:
    """Mở khóa phần ngọn của MobileNetV3 để tinh chỉnh, giữ nguyên BatchNormalization ở chế độ đóng băng."""
    backbone.trainable = True
    for layer in backbone.layers[:-unfreeze_last_n]:
        layer.trainable = False
    for layer in backbone.layers[-unfreeze_last_n:]:
        if isinstance(layer, tf.keras.layers.BatchNormalization):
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


def evaluate_and_save_metrics(
    model: tf.keras.Model,
    val_ds: tf.data.Dataset,
    output_dir: Path,
    model_version: str,
) -> dict:
    y_true: list[int] = []
    y_pred: list[int] = []
    confidences: list[float] = []

    for images, labels in val_ds:
        probs = model.predict(images, verbose=0)
        preds = np.argmax(probs, axis=1)
        max_probs = np.max(probs, axis=1)
        y_true.extend(labels.numpy().tolist())
        y_pred.extend(preds.tolist())
        confidences.extend(max_probs.tolist())

    report = classification_report(
        y_true,
        y_pred,
        target_names=CANONICAL_CLASSES,
        output_dict=True,
        zero_division=0,
    )
    cm = confusion_matrix(y_true, y_pred, labels=list(range(len(CANONICAL_CLASSES)))).tolist()
    correct_mask = np.array(y_true) == np.array(y_pred)
    conf_arr = np.array(confidences)

    metrics = {
        "model_version": model_version,
        "classes": CANONICAL_CLASSES,
        "val_samples": len(y_true),
        "val_accuracy": round(float(np.mean(correct_mask)), 4),
        "mean_confidence_correct": round(float(np.mean(conf_arr[correct_mask])) if np.any(correct_mask) else 0.0, 4),
        "mean_confidence_wrong": round(float(np.mean(conf_arr[~correct_mask])) if np.any(~correct_mask) else 0.0, 4),
        "reward_threshold_85_coverage": round(float(np.mean(conf_arr >= 0.85)), 4),
        "per_class": {cls: report[cls] for cls in CANONICAL_CLASSES},
        "confusion_matrix": cm,
    }
    metrics_path = output_dir / "metrics.json"
    metrics_path.write_text(json.dumps(metrics, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[METRICS] Val Accuracy = {metrics['val_accuracy']*100:.2f}% · Lưu chi tiết tại {metrics_path}")
    return metrics


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Huấn luyện MobileNetV3 8 lớp rác EcoSnap và xuất TFLite kèm Metadata chuẩn MediaPipe."
    )
    parser.add_argument(
        "--data-dir",
        type=Path,
        required=True,
        help="Thư mục dữ liệu chứa hai thư mục con train/ và val/ (mỗi bên 8 lớp chuẩn)",
    )
    parser.add_argument(
        "--feedback-zip",
        type=Path,
        default=None,
        help="Tệp .zip xuất từ GET /api/v1/admin/dataset/export để fine-tune Active Learning",
    )
    parser.add_argument("--feedback-oversample", type=int, default=2)
    parser.add_argument("--variant", choices=["small", "large"], default="small")
    parser.add_argument("--input-size", type=int, default=224)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--head-epochs", type=int, default=8)
    parser.add_argument("--finetune-epochs", type=int, default=15)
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
        counts = merge_training_workspace(
            train_dir=train_src,
            feedback_zip=args.feedback_zip,
            feedback_oversample=args.feedback_oversample,
            workspace_train_dir=merged_train_dir,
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

        model, backbone = build_mobilenetv3_model(
            variant=args.variant,
            input_size=args.input_size,
            num_classes=len(CANONICAL_CLASSES),
        )

        # Pha 1: Huấn luyện tầng phân loại mới (backbone đóng băng)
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

        # Pha 2: Mở khóa các tầng trên của MobileNetV3 để tinh chỉnh đặc trưng rác thải
        if args.finetune_epochs > 0:
            print(f"\n--- PHA 2: Fine-tune MobileNetV3 ({args.finetune_epochs} epochs) ---")
            unfreeze_top_layers(backbone, unfreeze_last_n=45)
            steps_per_epoch = max(1, sum(counts.values()) // args.batch_size)
            cosine_lr = tf.keras.optimizers.schedules.CosineDecay(
                initial_learning_rate=1e-4,
                decay_steps=steps_per_epoch * args.finetune_epochs,
                alpha=0.05,
            )
            callbacks = [
                tf.keras.callbacks.EarlyStopping(
                    monitor="val_accuracy",
                    patience=4,
                    restore_best_weights=True,
                )
            ]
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

        evaluate_and_save_metrics(model, val_ds, args.output_dir, args.model_version)

        raw_tflite = args.output_dir / f"{args.model_version}_raw.tflite"
        final_tflite = args.output_dir / "waste_classifier.tflite"
        raw_bytes = convert_to_tflite(model, args.quantization, train_ds)
        raw_tflite.write_bytes(raw_bytes)

        write_classifier_metadata(
            raw_tflite_path=raw_tflite,
            output_tflite_path=final_tflite,
            labels=CANONICAL_CLASSES,
            normalization="minus_one_to_one",
        )
        verify_with_mediapipe(final_tflite, input_size=args.input_size)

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
