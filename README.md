<div align="center">
  <h1>EcoSnap</h1>
  <p><strong>Ứng dụng Android nhận diện &amp; phân loại rác thải bằng AI ngay trên thiết bị, tích điểm xanh và đổi cây tại điểm đối tác</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-minSdk_24_%7C_targetSdk_37-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android minSdk 24 targetSdk 37" />
    <img src="https://img.shields.io/badge/Android_App-Kotlin_%2B_AGP_9.3.3-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Android Kotlin AGP 9.3.3" />
    <img src="https://img.shields.io/badge/On--Device_AI-MobileNetV3_%2B_MediaPipe-FF6F00?style=flat-square&logo=tensorflow&logoColor=white" alt="MobileNetV3 + MediaPipe" />
    <img src="https://img.shields.io/badge/Backend-Kotlin_2.2_%2B_Spring_Boot_4-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Kotlin + Spring Boot 4" />
    <img src="https://img.shields.io/badge/Database-PostgreSQL_16%2B-336791?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL 16+" />
    <img src="https://img.shields.io/badge/License-AGPL--3.0-blue?style=flat-square" alt="AGPL-3.0" />
  </p>

  <p>
    <a href="#tong-quan">Tổng Quan</a> ·
    <a href="#tinh-nang">Tính Năng</a> ·
    <a href="#kien-truc">Kiến Trúc &amp; Luồng Nghiệp Vụ</a> ·
    <a href="#quy-tac">Quy Tắc Nghiệp Vụ</a> ·
    <a href="#api">REST API</a> ·
    <a href="#cong-nghe">Công Nghệ</a> ·
    <a href="#cau-truc">Cấu Trúc Thư Mục</a> ·
    <a href="#cai-dat">Cài Đặt &amp; Chạy Thử</a> ·
    <a href="#trien-khai">Triển Khai</a>
  </p>
</div>

---

<a id="tong-quan"></a>
## 1. Tổng Quan

Phân loại rác tại nguồn là bước nền tảng để giảm tải bãi chôn lấp và tăng tỷ lệ tái chế, nhưng người dùng phổ thông thường gặp ba rào cản:

1. **Khó nhận biết đúng nhóm rác:** nhựa, giấy dính dầu, pin cũ, rác điện tử rất dễ bị bỏ nhầm vào rác sinh hoạt.
2. **Thiếu hướng dẫn xử lý & điểm thu gom:** không biết sơ chế (rửa sạch, ép dẹp, tách rác nguy hại) hay nơi mang rác đi.
3. **Thiếu động lực duy trì thói quen:** phân loại thủ công không có phần thưởng hay sự ghi nhận.

**EcoSnap** giải quyết bằng một hệ thống gồm các thành phần sau:

| Thành phần | Thư mục | Vai trò |
| :--- | :--- | :--- |
| **Ứng dụng Android** | [`android-app/`](android-app/README.md) | Chụp ảnh, nhận diện rác bằng **MobileNetV3 + MediaPipe** ngay trên máy, tích điểm, đổi cây, bản đồ điểm thu gom. Một app chung cho 3 vai trò: **Người dùng**, **Đối tác** (cửa hàng cây), **Quản trị viên**. |
| **Backend REST API** | [`backend/`](backend/README.md) | Kotlin + Spring Boot 4 + PostgreSQL: xác thực JWT/OTP email, chống gian lận khi tích điểm, sổ cái điểm, đổi cây bằng QR, Active Learning. Kèm **website quản trị** tại `/admin/`. |
| **Cơ sở dữ liệu** | [`database.md`](database.md) | PostgreSQL 16+, 23 bảng, schema quản lý bằng Flyway. |
| **Pipeline ML** | [`ml/`](ml/README.md) | Chuẩn bị dữ liệu, huấn luyện MobileNetV3, gắn TFLite Metadata, huấn luyện lại từ phản hồi của người dùng. |

Bốn ý tưởng cốt lõi:

- **Nhận diện tại chỗ, không cần mạng:** model `.tflite` (kèm TFLite Model Metadata) chạy qua **MediaPipe Tasks Vision `ImageClassifier`**, phân loại **10 nhãn** — 8 nhóm rác (`plastic`, `paper`, `metal`, `glass`, `organic`, `battery`, `electronics`, `general`) cùng 2 nhãn chỉ có trong model là `textile` (quần áo, giày dép) và `not_waste` (không phải rác). Kết quả đi kèm hướng dẫn xử lý và cảnh báo rác nguy hại.
- **Tích điểm có kiểm soát:** server chỉ cộng điểm khi độ tin cậy `≥ 0.85`, chặn ảnh trùng toàn hệ thống (`SHA-256`), giới hạn `100` điểm/ngày, khóa dòng `customers` (`FOR UPDATE`) và ghi **sổ cái điểm bất biến** (`point_transactions`).
- **Đổi cây qua đối tác:** người dùng đổi điểm lấy **mã QR hiệu lực 30 ngày** (giữ chỗ tồn kho), đến cửa hàng đối tác; nhân viên quét QR + `barcode` từng chậu cây để giao cây và xuất hóa đơn `HD-YYYYMMDD-XXXXXX`.
- **Active Learning:** người dùng sửa nhãn hoặc báo nhận diện sai → Admin duyệt nhãn chuẩn → export gói `.zip` ImageFolder + `manifest.csv` → huấn luyện lại → phát hành `model_versions` mới.

---

<a id="tinh-nang"></a>
## 2. Tính Năng Theo Vai Trò

### 2.1. Người dùng (`role = user`)

| Tính năng | Mô tả |
| :--- | :--- |
| **Tài khoản** | Đăng ký + xác nhận email bằng **OTP**, đăng nhập, quên/đặt lại mật khẩu, đổi mật khẩu, sửa hồ sơ, ảnh đại diện |
| **Quét rác** | Chụp bằng CameraX hoặc chọn ảnh; xem top dự đoán, **xác nhận hoặc đổi nhãn** trước khi lưu; `textile` chỉ hướng dẫn, `not_waste` báo "Đây không phải là rác" (cả hai không lưu, không cộng điểm); độ tin cậy dưới 0.55 cũng báo không nhận ra, người dùng tự chọn loại để lưu nhưng không cộng điểm |
| **Điểm & thống kê** | Điểm hiện có / tích lũy, biểu đồ theo tuần/tháng và theo nhóm rác (MPAndroidChart), lịch sử quét (xóa mềm) |
| **Tra cứu** | Tra cứu vật phẩm thuộc nhóm rác nào (tìm không dấu, `pg_trgm`) |
| **Đổi cây** | Xem danh mục cây + tồn kho khả dụng, chi tiết cây, tìm đối tác gần nhất, tạo/hủy phiếu QR, xem "Mã của tôi" |
| **Bản đồ** | Điểm thu gom trên **osmdroid** (OpenStreetMap), tìm địa chỉ bằng geocoder, đề xuất điểm thu gom mới |
| **Giao diện** | Chủ đề Noel tự bật từ 01/12 đến hết 31/12 (có thể chọn thủ công) |

### 2.2. Đối tác (`role = partner`)

| Vai trò trong trạm | Tính năng |
| :--- | :--- |
| **Staff** | Quét QR người dùng + quét `barcode` chậu cây để giao cây & xuất hóa đơn; xem kho cây; xem lịch sử đổi |
| **Manager** (gồm toàn bộ quyền Staff) | Nhập kho theo lô (server tự sinh `barcode`, in nhãn **Code 128** ra PDF), sửa/đề xuất loại cây, báo cây hỏng, quản lý nhân sự trạm, cập nhật hồ sơ & giờ mở cửa, thống kê trạm |

### 2.3. Quản trị viên (`role = admin`)

Dùng cả **app Android** (Tổng quan, Tài khoản, Điểm gom, Danh mục, Email, duyệt phản hồi AI) lẫn **website `/admin/`** (Tổng quan, Người dùng, Cửa hàng đối tác, Cây xanh, Điểm thu gom, Phản hồi AI, Model AI, Cơ sở dữ liệu chỉ-đọc):

- Quản lý người dùng, cửa hàng đối tác (tạo kèm tài khoản manager), danh mục cây (duyệt/từ chối đề xuất của đối tác).
- Duyệt điểm thu gom do người dùng đề xuất.
- Duyệt phản hồi nhận diện sai, export dataset, đánh dấu đã train, phát hành model mới.
- Xem nhật ký email (OTP, mã QR đổi cây) và thống kê toàn hệ thống.

---

<a id="kien-truc"></a>
## 3. Kiến Trúc & Luồng Nghiệp Vụ

### 3.1. Kiến trúc tổng thể

```mermaid
flowchart LR
  subgraph Mobile["Android App (Kotlin)"]
    direction TB
    Cam["CameraX / Thư viện ảnh"]
    AI["MediaPipe ImageClassifier\n(MobileNetV3 .tflite, 10 nhãn)"]
    UI["Giao diện 3 vai trò\n(Retrofit + osmdroid + ZXing)"]
    Cam --> AI --> UI
  end

  subgraph Backend["Backend (Kotlin + Spring Boot 4)"]
    direction TB
    Sec["Spring Security\n(JwtAuthFilter + role)"]
    Ctrl["Controllers + Validation"]
    Svc["Services (@Transactional + JdbcClient)"]
    Store["Lưu file: /uploads"]
    Web["Website quản trị /admin/"]
    Sec --> Ctrl --> Svc --> Store
  end

  subgraph DB["PostgreSQL 16+"]
    Tables["23 bảng · Flyway V1–V4\nGiST earthdistance · GIN pg_trgm · JSONB"]
  end

  subgraph Train["Pipeline ML (Python / Colab)"]
    direction TB
    Export["Dataset export (.zip ImageFolder)"]
    Retrain["Huấn luyện lại MobileNetV3"]
    Export --> Retrain
  end

  UI -->|"HTTPS + Bearer JWT"| Sec
  Svc -->|"JdbcClient / HikariCP"| Tables
  Web -->|"/api/v1/admin/**"| Sec
  Export -.->|"GET /admin/dataset/export"| Ctrl
  Retrain -.->|"POST /admin/models (.tflite)"| Ctrl
```

### 3.2. Luồng quét rác & tích điểm (`POST /api/v1/scans`)

```mermaid
sequenceDiagram
  autonumber
  actor User as Người dùng
  participant App as Android App (MediaPipe)
  participant API as Spring Boot API
  participant DB as PostgreSQL

  User->>App: Chụp / chọn ảnh
  App->>App: Suy luận MobileNetV3 → (category_code, confidence, model_version)
  alt not_waste / textile
    App-->>User: Chỉ hiển thị kết quả & hướng dẫn, không gửi server
  else 8 nhóm rác
    User->>App: Xác nhận hoặc đổi nhãn
    App->>API: POST /scans (image, category_code, confidence, model_version, confirmed, predicted_category_code)
    API->>API: Kiểm tra JWT + phiên chưa thu hồi; kiểm tra ảnh JPEG/PNG ≤ 8 MB
    API->>DB: Khóa customers (FOR UPDATE), đọc daily_scan_limits
    API->>DB: Từ chối nếu image_sha256 đã tồn tại (409 DUPLICATE_IMAGE)
    alt confirmed VÀ confidence ≥ 0.85
      API->>DB: INSERT scans (points_earned = min(điểm nhóm, điểm còn lại trong ngày))
      API->>DB: PointLedgerService: +điểm vào point_transactions
    else chưa xác nhận hoặc confidence < 0.85
      API->>DB: INSERT scans (points_earned = 0)
    end
    opt Người dùng đổi sang nhãn khác nhãn AI
      API->>DB: Tự ghi scan_feedbacks (tín hiệu Active Learning)
    end
    API-->>App: scan, total_points, points_today, daily_points_cap, points_forfeited
  end
```

Khi người dùng đổi sang nhóm có điểm cao hơn nhãn AI dự đoán, điểm cộng là `min(điểm nhóm đã chọn, điểm nhóm AI dự đoán)` để tránh lợi dụng đổi nhãn.

### 3.3. Luồng đổi cây bằng QR

1. **Tạo phiếu (`POST /rewards/redemptions`):** khóa dòng `plants`, tính `tồn kho khả dụng = plant_items 'available' − phiếu 'pending' còn hạn`, trừ điểm qua sổ cái, tạo mã QR hiệu lực **30 ngày**.
2. **Tại cửa hàng:** nhân viên kiểm tra QR (`GET /partner/redemptions/check`), rồi `POST /partner/redemptions/verify` kèm `barcode` của chậu cây → giao cây atomic + xuất hóa đơn `HD-YYYYMMDD-XXXXXX`. Email chứa mã QR được gửi cho người dùng ngay khi tạo phiếu.
3. **Hủy / quá hạn:** hủy trước hạn được hoàn điểm; quá hạn thì phiếu chuyển `expired`, **mất mã và không hoàn điểm**. `ScheduledMaintenanceJob` chạy mỗi giờ để đánh dấu quá hạn, dọn phiên hết hạn và cân bằng lại giữ chỗ (nhả/hủy-hoàn điểm phiếu không còn cây để giao, kèm email thông báo).

### 3.4. Vòng lặp Active Learning

1. **Người dùng báo sai** (`POST /scans/{scanId}/feedback`) hoặc tự đổi nhãn khi quét. Hệ thống **không sửa đè nhãn gốc** của `scans`.
2. **Admin duyệt** (`PATCH /admin/feedbacks/{id}/review`): `approved` (chốt `verified_category_code`) hoặc `rejected`, ghi `audit_logs`.
3. **Export** (`GET /admin/dataset/export`): `.zip` ImageFolder + `manifest.csv` chứa một trang mẫu đã duyệt và con trỏ cho trang tiếp theo. Script tự động tải cả các trang cũ để giữ tập đánh giá ổn định.
4. **Huấn luyện lại** bằng [`ml/`](ml/README.md), đăng model qua `POST /admin/models` rồi `POST /admin/dataset/mark-trained`. Dùng báo cáo feedback_usage.json để ghi nhận riêng mẫu huấn luyện và mẫu đánh giá. Ngưỡng tự động: đủ **50** mẫu đã duyệt chưa train.

> **Cập nhật OTA.** Khi mở màn hình chính của người dùng trên mạng không tính phí dữ liệu, app kiểm tra `GET /models/latest`. Nếu có bản cập nhật, app tải qua HTTPS cùng máy chủ, kiểm tra SHA-256, thứ tự 10 nhãn và chạy thử MediaPipe trước khi chuyển phiên bản. Khi tải thất bại, app giữ model hiện tại. APK vẫn có sẵn model để quét ngoại tuyến.

---

<a id="quy-tac"></a>
## 4. Quy Tắc Nghiệp Vụ

Giá trị mặc định lấy từ `backend/src/main/resources/application.yml` (`app.*`) và `waste_categories` trong `V2__seed_catalog.sql`:

| Tham số | Giá trị | Ghi chú |
| :--- | :---: | :--- |
| `app.scan.min-confidence` | `0.85` | Chỉ cộng điểm khi `confidence ≥ 0.85` (app cũng dùng `MIN_REWARD_CONFIDENCE = 0.85`) |
| `app.scan.points-per-scan` | `10` | Điểm dự phòng khi nhóm rác không khai báo `reward_points` |
| `app.scan.daily-points-cap` | `100` | Trần **điểm** cộng mỗi ngày, không giới hạn số lần quét; phần vượt trần bị bỏ, không cộng dồn |
| `app.scan.max-image-mb` | `8` | Ảnh JPEG/PNG tối đa 8 MB (multipart tối đa 25 MB) |
| `app.reward.qr-valid-days` | `30` | Hiệu lực phiếu QR đổi cây |
| `app.jwt.expiration-ms` | `604800000` | JWT 7 ngày |

Điểm thưởng mỗi lần quét theo nhóm: `plastic` 10 · `paper` 8 · `metal` 12 · `glass` 10 · `organic` 5 · `battery` 20 · `electronics` 15 · `general` 5.

---

<a id="api"></a>
## 5. REST API (`/api/v1`)

Lỗi trả về dạng `{ "error": { "code": "...", "message": "..." } }`. Quyền được kiểm tra trong `SecurityConfig`; `partner (manager)` nghĩa là `partner_staffs.staff_role = 'manager'`.

| Nhóm | Endpoint | Quyền |
| :--- | :--- | :---: |
| **System** | `GET /health` | Public |
| **Auth** | `POST /auth/register`, `/auth/confirm`, `/auth/resend-code`, `/auth/forgot-password`, `/auth/reset-password`, `/auth/login` | Public |
| **Auth** | `POST /auth/logout`, `GET/PUT /auth/me`, `POST /auth/me/avatar` | Đăng nhập |
| **Catalog** | `GET /categories`, `GET /items` (tra cứu vật phẩm) | Public |
| **Map** | `GET /collection-points[/{id}]` · `POST /collection-points` (đề xuất) | Public · Đăng nhập |
| **Scans** | `POST /scans`, `GET /scans`, `GET /scans/stats`, `GET/DELETE /scans/{id}` | `user` |
| **Feedback** | `POST /scans/{scanId}/feedback`, `GET /scans/feedbacks/me` | `user` |
| **Rewards** | `GET /rewards/plants[/{id}]`, `GET /rewards/partners`, `GET /rewards/points/history`, `POST/GET /rewards/redemptions`, `GET /rewards/redemptions/{id}`, `POST .../{id}/cancel` | `user` |
| **Rewards** | `GET /rewards/redemptions/by-code/{code}` | Đăng nhập |
| **Partner** | `GET /partner/plants`, `/partner/plants/items`, `/partner/plants/summary`, `/partner/summary`, `/partner/redemptions`, `/partner/redemptions/check`, `/partner/receipts`, `PATCH /partner/plants/items/{id}`, `POST /partner/plants/proposals` | `partner` / `admin` |
| **Partner** | `POST /partner/redemptions/verify` | `partner` (staff & manager) |
| **Partner** | `POST /partner/plants/items`, `PUT /partner/plants/{id}`, `GET /partner/stats`, `GET/POST /partner/staff`, `PATCH /partner/staff/{userId}/status`, `PATCH /partner/profile` | `partner (manager)` / `admin` |
| **Partner** | `GET /partner/receipts/{receiptNo}` | Đăng nhập |
| **Admin** | `GET /admin/stats`, `/admin/email-log`; `GET/PUT /admin/users`; `GET/POST/PUT/DELETE /admin/partners`, `POST /admin/partners/{id}/managers`; `GET/POST/PUT/DELETE /admin/plants`, `POST .../approve|reject`; `GET/PATCH/DELETE /admin/collection-points` | `admin` |
| **Admin ML** | `GET /admin/feedbacks`, `PATCH /admin/feedbacks/{id}/review`, `GET /admin/dataset/export`, `POST /admin/dataset/mark-trained`, `GET/POST /admin/models` | `admin` |
| **Admin DB** | `GET /admin/database/tables[/{table}]` (chỉ đọc, che mật khẩu/token/OTP/QR) | `admin` |
| **Models** | `GET /models/latest` | Public |

---

<a id="cong-nghe"></a>
## 6. Công Nghệ

| Tầng | Công nghệ | Phiên bản |
| :--- | :--- | :--- |
| **Android** | Kotlin, ViewBinding, Coroutines, Retrofit + OkHttp + Gson, Glide, MPAndroidChart, CameraX, osmdroid, ZXing, Material | AGP `9.3.3`, `compileSdk`/`targetSdk` 37, `minSdk` 24, Java 17, CameraX `1.4.1`, Retrofit `2.11.0`, osmdroid `6.1.18`, Material `1.12.0` |
| **On-device AI** | MobileNetV3 `.tflite` + **MediaPipe Tasks Vision** (`ImageClassifier`) | MediaPipe `0.10.29` |
| **Backend** | Kotlin, Spring Boot (`webmvc`, `jdbc`/`JdbcClient`, `security`, `validation`, `mail`), Flyway, JJWT, ZXing (sinh QR), Jackson 3 | Kotlin `2.2.21`, Spring Boot `4.0.1`, JJWT `0.13.0`, JDK 21, Gradle `9.5.0` |
| **Database** | PostgreSQL: `cube` + `earthdistance` (GiST), `pg_trgm` + `unaccent` (GIN), `JSONB`, Partial Unique Index | PostgreSQL 15+ (khuyến nghị 16+) |
| **ML** | TensorFlow / Keras, MediaPipe Model Maker metadata writer | Python 3.10–3.12 |
| **Hạ tầng** | Docker, Docker Compose, Caddy (HTTPS tự động), GitHub Actions + GHCR, AWS EC2, Neon PostgreSQL | |
| **Kiểm thử** | JUnit 5, Spring Test, Testcontainers PostgreSQL (backend); JUnit 4 + Robolectric (Android) | |

---

<a id="cau-truc"></a>
## 7. Cấu Trúc Thư Mục

```text
ecosnap/
├── android-app/                 # Ứng dụng Android (package com.mobile.ecosnap)
│   ├── app/src/main/java/com/mobile/ecosnap/
│   │   ├── core/                # ai, config, data (Retrofit), model, network, session, theme, ui, util
│   │   └── ui/                  # auth, user, partner, admin
│   ├── app/src/main/assets/     # waste_classifier.tflite + labels.txt (10 nhãn)
│   └── PHOTO_CREDITS.md
├── backend/                     # REST API Kotlin + Spring Boot 4
│   ├── src/main/kotlin/com/ecosnap/
│   │   ├── auth/ security/ config/ common/ health/
│   │   ├── catalog/ scan/ ledger/ reward/ partner/ map/
│   │   ├── feedback/ model/ storage/ mail/
│   │   └── admin/ portal/       # API quản trị & mở rộng cho app/website
│   ├── src/main/resources/
│   │   ├── application{,-dev,-prod}.yml
│   │   ├── db/migration/        # V1–V4
│   │   └── static/admin/        # Website quản trị (HTML/CSS/JS thuần)
│   ├── src/test/kotlin/         # Unit, @WebMvcTest, Testcontainers
│   ├── Dockerfile
│   └── .env.example
├── assets/                      # Logo, icon, hình nền dùng chung cho app và website, chia theo theme
├── ml/                          # Pipeline huấn luyện MobileNetV3 + Colab notebooks
├── .github/workflows/           # deploy.yml, ml-retrain-check.yml
├── docker-compose.yml           # Chạy local: PostgreSQL + backend
├── docker-compose.prod.yml      # Production: backend (GHCR) + Caddy
├── Caddyfile
├── database.md                  # Đặc tả cơ sở dữ liệu
└── LICENSE                      # GNU AGPL v3
```

---

<a id="cai-dat"></a>
## 8. Cài Đặt & Chạy Thử

### 8.1. Yêu cầu

- **JDK 21+** (có thể dùng JBR đi kèm Android Studio) cho backend; **Android Studio** (SDK 37, JDK 17+) cho app.
- **PostgreSQL 15+** (khuyến nghị 16+) hoặc **Docker**.

### 8.2. Cách nhanh nhất: Docker Compose (PostgreSQL + backend)

```bash
# Tùy chọn: DEMO_BOOTSTRAP=true để tạo tài khoản & dữ liệu demo
DEMO_BOOTSTRAP=true docker compose up -d --build
curl http://localhost:3000/api/v1/health     # {"status":"ok"}
```

PostgreSQL được publish ở cổng `5433` trên máy host (tránh đụng cổng `5432`). Dữ liệu và ảnh nằm trong volume `ecosnap_pgdata` / `ecosnap_uploads`.

### 8.3. Chạy backend trực tiếp bằng Gradle

```bash
createdb -U postgres -E UTF8 ecosnap          # Flyway tự tạo schema khi backend khởi động
cd backend
cp .env.example .env                           # điền DB_PASSWORD, JWT_SECRET (>= 32 ký tự)
./gradlew bootRun                              # Windows: .\gradlew.bat bootRun
./gradlew bootRun --args="--spring.profiles.active=dev"   # kèm dữ liệu demo
./gradlew test                                 # test Testcontainers tự chạy khi có Docker
```

Chi tiết biến môi trường, profile và website quản trị: xem [`backend/README.md`](backend/README.md). Tài khoản demo (chỉ profile `dev`): xem [`database.md`](database.md#tai-khoan-demo).

### 8.4. Chạy ứng dụng Android

Mở `android-app/` bằng Android Studio và chạy cấu hình `app`. Mặc định app gọi server production (`ECOSNAP_BASE_URL` trong `android-app/gradle.properties`). Để trỏ về backend local, ghi đè khi build:

| Môi trường | Lệnh / cấu hình | Ghi chú |
| :--- | :--- | :--- |
| **Emulator** | `./gradlew assembleDebug -PECOSNAP_BASE_URL=http://10.0.2.2:3000` | `10.0.2.2` trỏ về `localhost` của máy host |
| **Thiết bị thật qua USB** | `-PECOSNAP_BASE_URL=http://127.0.0.1:3000` | Build Debug tự chạy `adb reverse tcp:3000 tcp:3000` cho thiết bị đang cắm |
| **Thiết bị thật qua Wi-Fi** | `-PECOSNAP_BASE_URL=http://<IP-LAN>:3000` | Cùng mạng; đặt `PUBLIC_BASE_URL` của backend khớp địa chỉ này |

Hoặc sửa `ECOSNAP_BASE_URL` trong `android-app/gradle.properties`. URL được chuẩn hóa về dạng `.../api/v1/`. Chi tiết: [`android-app/README.md`](android-app/README.md).

### 8.5. Kiểm thử

```bash
cd backend && ./gradlew test        # ~80 test: bảo mật, scan, reward, partner, feedback, OTP, map...
cd android-app && ./gradlew testDebugUnitTest   # Robolectric + unit test (classifier, auth, theme, UI tour)
```

---

<a id="trien-khai"></a>
## 9. Triển Khai

| Thành phần | Cách triển khai |
| :--- | :--- |
| **Backend** | Push lên `main` (đổi file trong `backend/**`) → GitHub Actions build image, đẩy lên **GHCR** (`ghcr.io/smolquynhanh/ecosnap-backend:latest`) rồi SSH vào EC2 chạy `docker compose -f docker-compose.prod.yml pull && up -d`. |
| **Reverse proxy / HTTPS** | **Caddy** tự cấp chứng chỉ cho `ecosnap-project.duckdns.org` và proxy về `backend:3000`. |
| **Database** | PostgreSQL trên **Neon** qua `DATABASE_URL` (profile `prod`, pool nhỏ để Neon tự ngủ khi rảnh). |
| **Cấu hình trên server** | `/opt/ecosnap/{docker-compose.prod.yml, Caddyfile, .env}`; `.env` cần tối thiểu `DATABASE_URL`, `JWT_SECRET`, `PUBLIC_BASE_URL`, và (nếu gửi email) `MAIL_*`. Tạo admin đầu tiên bằng `INITIAL_ADMIN_EMAIL` / `INITIAL_ADMIN_PASSWORD`; **không** bật `DEMO_BOOTSTRAP` trên production. |
| **Kiểm tra train lại model** | Workflow `ml-retrain-check.yml` (hiện chỉ chạy thủ công; bỏ comment dòng `cron` sau khi thêm secrets). |

---

## 10. Giấy Phép & Ghi Công

- Mã nguồn phát hành theo **GNU Affero General Public License v3.0** (xem [`LICENSE`](LICENSE)).
- Nguồn & giấy phép các bộ dữ liệu huấn luyện: [`ml/DATASETS.md`](ml/DATASETS.md).
- Ảnh cây trong app: [`android-app/PHOTO_CREDITS.md`](android-app/PHOTO_CREDITS.md). Bản đồ: © đóng góp viên [OpenStreetMap](https://www.openstreetmap.org/copyright).
