# Pipeline Huấn Luyện MobileNetV3 + MediaPipe TFLite Metadata (`ml/`)

Thư mục này chứa toàn bộ quy trình chuẩn bị dữ liệu, huấn luyện **MobileNetV3 (Small / Large)** cho **8 nhóm rác EcoSnap và hai lớp `textile`, `not_waste`**, nhúng **TFLite Model Metadata** chuẩn **MediaPipe Tasks Vision (`ImageClassifier`)** và kiểm thử model trước khi đóng gói vào ứng dụng Android hoặc đăng lên backend (`POST /api/v1/admin/models`).

| Tệp | Vai trò |
| :--- | :--- |
| `prepare_dataset.py` | Gom nhiều bộ dữ liệu về 10 thư mục lớp, chia `train/val/test`, loại ảnh trùng |
| `taco_to_folders.py` | Cắt bbox TACO (COCO) thành thư mục theo lớp |
| `train_mobilenetv3.py` | Huấn luyện 2 pha, xuất `.tflite`, gắn metadata, đánh giá, chép vào Android |
| `attach_metadata.py` | Gắn metadata + smoke test cho `.tflite` đã train ở nơi khác |
| `mp_eval.py` | Chạy MediaPipe `ImageClassifier` trên danh sách ảnh (được `train_mobilenetv3.py` gọi để đối chiếu Keras ↔ TFLite) |
| `auto_retrain.py` | Vòng lặp Active Learning tự động: đếm mẫu → train → cổng chất lượng → đăng model |
| `colab_train_full.ipynb` | Notebook Colab tải toàn bộ dữ liệu và train từ đầu |
| `colab_retrain.ipynb` | Notebook Colab train lại từ phản hồi người dùng |
| [`DATASETS.md`](DATASETS.md) | Nguồn, giấy phép, quy ước nhãn của các bộ dữ liệu |

## 1. Thứ tự 10 nhãn chuẩn (bắt buộc đồng nhất)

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
| `7` | `general` | Rác sinh hoạt khác | Kaggle Garbage (`trash`) + ảnh thực tế Việt Nam |
| `8` | `textile` | Quần áo, giày dép (không phải danh mục trong DB) | Kaggle Garbage (`clothes`, `shoes`), RealWaste (`Textile Trash`) |
| `9` | `not_waste` | Không phải rác (không phải danh mục trong DB) | Tự gom: người, thú, đồ đạc, phòng, cây cối... |

`textile` chỉ có trong model: app hỏi tình trạng món đồ rồi hướng dẫn, không lưu và không cộng điểm (`WasteCatalog.TEXTILE`). Mọi model đưa vào app phải giữ đúng thứ tự 10 nhãn này; app hiện đã biết cả hai nhãn.

`not_waste` chỉ có trong model: app hiện "Đây không phải là rác", không lưu và không cộng điểm (`WasteCatalog.NOT_WASTE`). Đặt ảnh trong thư mục `not_waste/` (được phép có thư mục con) rồi truyền thư mục đó vào `--sources`.

> Ngưỡng cộng điểm `0.85` phải khớp ở hai nơi: `app.scan.min-confidence` (backend) và `OnDeviceWasteClassifier.MIN_REWARD_CONFIDENCE` (app).

---

## 2. Cài đặt môi trường (Google Colab hoặc máy tính cá nhân Python 3.10–3.12)

```bash
cd ml
pip install -r requirements.txt
```

*(Lưu ý: Script dùng trực tiếp `mediapipe.tasks.python.metadata.metadata_writers` đi kèm gói `mediapipe`, nên chạy mượt trên cả Python 3.11 / 3.12 của Google Colab mà không bị lỗi build gói `tflite-support` cũ).*

---

## 3. Quy trình 3 bước tạo `waste_classifier.tflite`

### Bước 1: Gom & chuẩn hóa thư mục dữ liệu về 10 lớp (`train/`, `val/`, `test/`)

Tải các bộ trong `DATASETS.md` (`colab_train_full.ipynb` làm sẵn bước này), cắt TACO, sau đó chạy:

```bash
python taco_to_folders.py --taco-dir ./raw/taco/data --output-dir ./raw/taco_cropped
python prepare_dataset.py \
  --sources ./raw/garbage ./raw/garbage_v2/standardized_384 ./raw/ewaste ./raw/realwaste ./raw/trashnet \
            ./raw/trashbox ./raw/trashbox_extra ./raw/taco_cropped ./raw/notwaste \
  --output-dir ./datasets/ecosnap_dataset \
  --val-ratio 0.1 --test-ratio 0.1 --folder-cap clothes=3000 shoes=1500
```

### Bước 2: Huấn luyện MobileNetV3 + gắn Metadata + chép thẳng vào Android

```bash
python train_mobilenetv3.py \
  --data-dir ./datasets/ecosnap_dataset \
  --variant large \
  --quantization float16 \
  --model-version mobilenetv3_v1.0.0 \
  --copy-to-android
```

Mặc định: MobileNetV3 **Large**, 8 epoch train head, tối đa 30 epoch fine-tune toàn bộ backbone (BatchNorm đóng băng),
dừng sớm nếu 6 epoch không cải thiện. Thêm `--checkpoint <tệp>.weights.h5` để lưu trọng số tốt nhất; bị ngắt giữa pha 2 thì
chạy lại với `--init-weights <tệp>.weights.h5 --head-epochs 0`.

Sau khi chạy xong:
- Tệp `android-app/app/src/main/assets/waste_classifier.tflite` đã có đầy đủ **NormalizationOptions (`mean=127.5, std=127.5`)** và **10 nhãn** nhúng bên trong, đã qua bước smoke test bằng `mediapipe.tasks.python.vision.ImageClassifier`. Cần build lại APK để model mới có hiệu lực.
- Hãy đảm bảo `--model-version` khớp `OnDeviceWasteClassifier.DEFAULT_MODEL_VERSION` (hiện là `mobilenetv3_v1.0.0`) và bản ghi trong `model_versions`, vì app gửi chuỗi này kèm mỗi lượt quét.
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
     --data-dir ./datasets/ecosnap_dataset \
     --feedback-zip ./dataset_export.zip \
     --feedback-oversample 2 \
     --model-version mobilenetv3_v1.1.0
   ```
3. Đăng tải bản `.tflite` mới lên Backend (xuất hiện ở `GET /api/v1/models/latest` khi được kích hoạt). Giữ `activate=false` cho tới khi đã xem `metrics.json`:
   ```bash
   curl -X POST http://localhost:3000/api/v1/admin/models \
     -H "Authorization: Bearer <ADMIN_JWT>" \
     -F "version=mobilenetv3_v1.1.0" \
     -F "architecture=MobileNetV3" \
     -F "runtime=MediaPipe" \
     -F "activate=false" \
     -F "file=@outputs/waste_classifier.tflite"
   ```
4. Sau khi đăng model, mở mục Phản hồi AI trên Android Admin, chọn Đánh dấu mẫu đã train và nhập **feedback_usage.json** trong thư mục kết quả. File ghi phiên bản model, feedback_ids đã dùng để huấn luyện và holdout_ids dành riêng cho đánh giá. Chỉ tạo báo cáo khi có huấn luyện và kiểm tra TFLite thành công.

**Xuất dữ liệu theo trang.** Cập nhật backend và chạy Flyway trước khi dùng script mới. Mỗi ZIP trả next_cursor.txt. Giá trị 0 kết thúc, giá trị khác 0 được gửi lại trong after_id. Script tự ghép các trang. Tùy chọn --page-size (tên cũ --max-export) giới hạn từng trang, mặc định 500 mẫu. Giữ nguyên tỷ lệ holdout giữa các lần huấn luyện.

> **Cập nhật OTA.** Khi mở màn hình chính của người dùng trên mạng không tính phí dữ liệu, app kiểm tra `GET /models/latest`. Nếu có bản cập nhật, app tải qua HTTPS cùng máy chủ, kiểm tra SHA-256, thứ tự 10 nhãn và chạy thử MediaPipe trước khi chuyển phiên bản. Khi tải thất bại, app giữ model hiện tại. APK vẫn có sẵn model để quét ngoại tuyến.

---

## 5. Tự động hóa train lại (`auto_retrain.py` + Colab)

**Quy tắc:** mỗi lần kiểm tra, nếu số mẫu phản hồi **đã duyệt, chưa train ≥ 50** thì train; nếu không đủ thì dừng.
Mẫu chưa dùng **không bị mất**: chúng chỉ được đánh dấu "đã train" khi train thành công, nên tự cộng dồn sang lần sau.

| Giai đoạn | Tần suất kiểm tra | Ngưỡng |
| :--- | :--- | :--- |
| Ít người dùng | 6 tháng/lần | 50 mẫu |
| Nhiều người dùng | Hằng tháng, đông thì hằng tuần | 50 (giảm bằng `--min-samples`) |

Workflow `.github/workflows/ml-retrain-check.yml` hiện **chỉ chạy thủ công** (`workflow_dispatch`); các dòng `cron` đang được comment. Để bật lịch: thêm secrets `ECOSNAP_API_BASE` (ví dụ `https://ecosnap-project.duckdns.org`), `ECOSNAP_ADMIN_EMAIL`, `ECOSNAP_ADMIN_PASSWORD`, rồi bỏ comment đúng một dòng `cron`. Workflow chỉ **đếm mẫu** và báo thất bại (GitHub gửi email) khi đủ mẫu; việc train thực hiện trên Colab. Đổi tần suất = sửa dòng `cron`, không cần sửa code.

**Chạy trên Google Colab (khuyến nghị):** mở `colab_retrain.ipynb`, chọn GPU T4, chạy lần lượt các ô.

**Luồng của `auto_retrain.py`:** đếm mẫu → (đủ) tải ZIP → train → **cổng chất lượng** (val_accuracy mới không được thấp hơn
model đang chạy quá `--max-drop`, mặc định 0.01) → đăng model (mặc định chưa kích hoạt OTA, thêm `--activate` để bật ngay) → ghi nhận riêng mẫu train và mẫu đánh giá theo báo cáo.
Độ chính xác được lưu vào `notes` của model (`val_accuracy=...`) để lần sau so sánh.

```bash
python auto_retrain.py --check-only                            # chỉ kiểm tra đủ mẫu chưa
python auto_retrain.py --data-dir ./datasets/ecosnap_dataset   # kiểm tra + train + đăng model (chưa kích hoạt)
python auto_retrain.py --data-dir ./datasets/ecosnap_dataset --activate   # đăng và kích hoạt ngay
python auto_retrain.py --data-dir ./datasets/ecosnap_dataset --force      # bỏ qua ngưỡng số mẫu (vẫn qua cổng chất lượng)
```
Biến môi trường (hoặc `--api-base`, `--email`, `--password`): `ECOSNAP_API_BASE`, `ECOSNAP_ADMIN_EMAIL`, `ECOSNAP_ADMIN_PASSWORD`. Mã thoát: 0 xong/chưa đủ mẫu · 1 lỗi · 2 không đạt chất lượng.


### Công cụ bổ sung
- `taco_to_folders.py`: chuyển TACO (COCO) thành thư mục theo lớp (cắt bbox) để đưa vào `prepare_dataset.py --sources`. Xem `DATASETS.md`.
- Sau khi train, `train_mobilenetv3.py` so Keras với TFLite (qua MediaPipe) trên cùng tập ảnh val; bất đồng top-1 quá `--max-tflite-gap` (2%) thì dừng với exit code 3.
- `metrics.json` → `test`: điểm trên tập test, tính cả theo từng lớp và từng nguồn ảnh (`by_source`). Đây là số nên báo cáo; `val_accuracy` hơi lạc quan vì val được dùng để chọn epoch.
- `metrics.json` có thêm `reward_threshold_85_precision`, `realworld_val` (20% ảnh feedback giữ lại, không vào train), `val_fingerprint` (hash nội dung val) và `tflite_parity`.
- `auto_retrain.py` tải TOÀN BỘ mẫu đã duyệt khi train (mẫu chưa train chỉ dùng để đếm ngưỡng), nên feedback cũ không bị quên và tập real-world val ổn định.
