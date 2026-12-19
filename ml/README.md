# Pipeline Huấn Luyện MobileNetV3 + MediaPipe TFLite Metadata (`ml/`)

Thư mục này chứa toàn bộ quy trình chuẩn bị dữ liệu, huấn luyện **MobileNetV3 (Small / Large)** cho **8 nhóm rác EcoSnap và hai lớp `textile`, `not_waste`**, nhúng **TFLite Model Metadata** chuẩn **MediaPipe Tasks Vision (`ImageClassifier`)** và kiểm thử model trước khi đưa vào ứng dụng Android hoặc phát hành OTA.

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

`textile` chỉ có trong model: app hỏi tình trạng món đồ rồi hướng dẫn, không lưu và không cộng điểm. Phải phát hành app biết nhãn này trước khi bật OTA model 10 lớp.

`not_waste` chỉ có trong model: app hiện "Không nhận ra rác", không lưu và không cộng điểm. Đặt ảnh trong thư mục `not_waste/` (được phép có thư mục con) rồi truyền thư mục đó vào `--sources`.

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
- Tệp `android-app/app/src/main/assets/waste_classifier.tflite` đã có đầy đủ **NormalizationOptions (`mean=127.5, std=127.5`)** và **10 nhãn** nhúng bên trong, đã qua bước smoke test bằng `mediapipe.tasks.python.vision.ImageClassifier`.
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
3. Đăng tải bản `.tflite` mới lên Backend để phân phối OTA:
   ```bash
   curl -X POST http://localhost:3000/api/v1/admin/models \
     -H "Authorization: Bearer <ADMIN_JWT>" \
     -F "version=mobilenetv3_v1.1.0" \
     -F "architecture=MobileNetV3" \
     -F "runtime=MediaPipe" \
     -F "activate=false" \   # đổi thành true chỉ sau khi đã xem metrics
     -F "file=@outputs/waste_classifier.tflite"
   ```
4. Đánh dấu các mẫu feedback đã được dùng để train qua `POST /api/v1/admin/dataset/mark-trained`.

---

## 5. Tự động hóa train lại (`auto_retrain.py` + Colab)

**Quy tắc:** mỗi lần kiểm tra, nếu số mẫu phản hồi **đã duyệt, chưa train ≥ 50** thì train; nếu không đủ thì dừng.
Mẫu chưa dùng **không bị mất**: chúng chỉ được đánh dấu "đã train" khi train thành công, nên tự cộng dồn sang lần sau.

| Giai đoạn | Tần suất kiểm tra | Ngưỡng |
| :--- | :--- | :--- |
| Hiện tại (ít người dùng) | 6 tháng/lần | 50 mẫu |
| Sau deploy | Hằng tháng, người dùng đông thì hằng tuần | 50 (giảm bằng `--min-samples`) |

Đổi tần suất = sửa một dòng `cron` trong `.github/workflows/ml-retrain-check.yml`, không cần sửa code.

**Chạy trên Google Colab (khuyến nghị):** mở `colab_retrain.ipynb`, chọn GPU T4, chạy lần lượt các ô.

**Luồng của `auto_retrain.py`:** đếm mẫu → (đủ) tải ZIP → train → **cổng chất lượng** (val_accuracy mới không được thấp hơn
model đang chạy quá `--max-drop`, mặc định 0.01) → đăng model (mặc định chưa kích hoạt OTA, thêm `--activate` để bật ngay) → đánh dấu đúng các mẫu trong ZIP.
Độ chính xác được lưu vào `notes` của model (`val_accuracy=...`) để lần sau so sánh.

```bash
python auto_retrain.py --check-only                      # chỉ kiểm tra đủ mẫu chưa
python auto_retrain.py --data-dir ./datasets/ecosnap_dataset   # kiểm tra + train + đăng model
python auto_retrain.py --data-dir ...                 # đăng, chưa bật OTA (mặc định)
```
Biến môi trường: `ECOSNAP_API_BASE`, `ECOSNAP_ADMIN_EMAIL`, `ECOSNAP_ADMIN_PASSWORD`. Mã thoát: 0 xong/chưa đủ mẫu · 1 lỗi · 2 không đạt chất lượng.


### Công cụ bổ sung
- `taco_to_folders.py`: chuyển TACO (COCO) thành thư mục theo lớp (cắt bbox) để đưa vào `prepare_dataset.py --sources`. Xem `DATASETS.md`.
- Sau khi train, `train_mobilenetv3.py` so Keras với TFLite (qua MediaPipe) trên cùng tập ảnh val; bất đồng top-1 quá `--max-tflite-gap` (1%) thì dừng với exit code 3.
- `metrics.json` → `test`: điểm trên tập test, tính cả theo từng lớp và từng nguồn ảnh (`by_source`). Đây là số nên báo cáo; `val_accuracy` hơi lạc quan vì val được dùng để chọn epoch.
- `metrics.json` có thêm `reward_threshold_85_precision`, `realworld_val` (20% ảnh feedback giữ lại, không vào train), `val_fingerprint` (hash nội dung val) và `tflite_parity`.
- `auto_retrain.py` tải TOÀN BỘ mẫu đã duyệt khi train (mẫu chưa train chỉ dùng để đếm ngưỡng), nên feedback cũ không bị quên và tập real-world val ổn định.
