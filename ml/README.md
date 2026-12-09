# Pipeline Huấn Luyện MobileNetV3 + MediaPipe TFLite Metadata (`ml/`)

Thư mục này chứa toàn bộ quy trình chuẩn bị dữ liệu, huấn luyện **MobileNetV3 (Small / Large)** cho **8 nhóm rác EcoSnap**, nhúng **TFLite Model Metadata** chuẩn **MediaPipe Tasks Vision (`ImageClassifier`)** và kiểm thử model trước khi đưa vào ứng dụng Android hoặc phát hành OTA.

## 1. Thứ tự 8 nhãn chuẩn (bắt buộc đồng nhất)

Khớp 100% giữa `V2__seed_catalog.sql`, `android-app/app/src/main/assets/labels.txt` và TFLite Metadata:

| Index | `category_code` | Tên hiển thị | Nguồn dữ liệu gợi ý |
| :---: | :--- | :--- | :--- |
| `0` | `plastic` | Nhựa tái chế | Kaggle Garbage Classification (`plastic`), TrashNet, TACO |
| `1` | `paper` | Giấy / Carton | Kaggle Garbage (`paper`, `cardboard`), TrashNet |
| `2` | `metal` | Kim loại | Kaggle Garbage (`metal`), TrashNet |
| `3` | `glass` | Thủy tinh | Kaggle Garbage (`brown-glass`, `green-glass`, `white-glass`), TrashNet |
| `4` | `organic` | Rác hữu cơ | Kaggle Garbage (`biological`) |
| `5` | `battery` | Rác nguy hại / Pin | Kaggle Garbage (`battery`) |
| `6` | `electronics` | Rác điện tử | Kaggle E-Waste Dataset (`keyboard`, `mouse`, `mobile`, `pcb`, `e-waste`) |
| `7` | `general` | Rác sinh hoạt khác | Kaggle Garbage (`trash`, `clothes`, `shoes`) + ảnh thực tế Việt Nam |

---

## 2. Cài đặt môi trường (Google Colab hoặc máy tính cá nhân Python 3.10–3.12)

```bash
cd ml
pip install -r requirements.txt
```

*(Lưu ý: Script dùng trực tiếp `mediapipe.tasks.python.metadata.metadata_writers` đi kèm gói `mediapipe`, nên chạy mượt trên cả Python 3.11 / 3.12 của Google Colab mà không bị lỗi build gói `tflite-support` cũ).*

---

## 3. Quy trình 3 bước tạo `waste_classifier.tflite`

### Bước 1: Gom & chuẩn hóa thư mục dữ liệu về 8 lớp (`train/` và `val/`)

Tải bộ **Kaggle Garbage Classification (12 classes)** và một bộ **E-Waste** bất kỳ, sau đó chạy:

```bash
python prepare_dataset.py \
  --sources ./raw_garbage_12cls ./raw_ewaste \
  --output-dir ./datasets/ecosnap_8cls \
  --val-ratio 0.15
```

### Bước 2: Huấn luyện MobileNetV3 + gắn Metadata + chép thẳng vào Android

```bash
python train_mobilenetv3.py \
  --data-dir ./datasets/ecosnap_8cls \
  --variant small \
  --quantization float16 \
  --model-version mobilenetv3_v1.0.0 \
  --copy-to-android
```

Sau khi chạy xong:
- Tệp `android-app/app/src/main/assets/waste_classifier.tflite` đã có đầy đủ **NormalizationOptions (`mean=127.5, std=127.5`)** và **8 nhãn** nhúng bên trong, đã qua bước smoke test bằng `mediapipe.tasks.python.vision.ImageClassifier`.
- Báo cáo độ chính xác từng lớp, ma trận nhầm lẫn và độ phủ ngưỡng thưởng `0.85` được lưu tại `ml/outputs/metrics.json`.

### Bước 3 (Tùy chọn): Gắn Metadata cho một tệp `.tflite` đã train sẵn từ Colab khác

- Nếu model Keras được khởi tạo với `include_preprocessing=False` (nhận `[-1, 1]`):
  ```bash
  python attach_metadata.py --input my_model.tflite --normalization minus_one_to_one
  ```
- Nếu model Keras MobileNetV3 để mặc định `include_preprocessing=True` (đã có tầng `Rescaling` bên trong graph, nhận `[0..255]`):
  ```bash
  python attach_metadata.py --input my_model.tflite --normalization raw_255
  ```
  > **Cảnh báo:** Không gắn `minus_one_to_one` cho model có `include_preprocessing=True`, vì sẽ gây chuẩn hóa hai lần làm model đoán sai hoàn toàn mà không báo lỗi!

---

## 4. Vòng lặp Active Learning & Phát hành OTA

1. Admin duyệt các mẫu báo sai trên ứng dụng/API, sau đó tải gói `.zip` từ `GET /api/v1/admin/dataset/export`.
2. Huấn luyện bổ sung (trộn tập gốc + gói `.zip` thực tế):
   ```bash
   python train_mobilenetv3.py \
     --data-dir ./datasets/ecosnap_8cls \
     --feedback-zip ./dataset_export.zip \
     --feedback-oversample 2 \
     --model-version mobilenetv3_v1.1.0
   ```
3. Đăng tải bản `.tflite` mới lên Backend để phân phối OTA:
   ```bash
   curl -X POST http://localhost:3000/api/v1/admin/models \
     -H "Authorization: Bearer <ADMIN_JWT>" \
     -F "version=mobilenetv3_v1.1.0" \
     -F "architecture=MobileNetV3" \
     -F "runtime=MediaPipe" \
     -F "activate=true" \
     -F "file=@outputs/waste_classifier.tflite"
   ```
4. Đánh dấu các mẫu feedback đã được dùng để train qua `POST /api/v1/admin/dataset/mark-trained`.
