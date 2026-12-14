<div align="center">
  <h1>EcoSnap</h1>
  <p><strong>Ứng Dụng Di Động Nhận Diện, Phân Loại Rác Thải Thông Minh &amp; Đổi Cây Xanh</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-minSdk_24_%7C_targetSdk_37-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android minSdk 24 targetSdk 37" />
    <img src="https://img.shields.io/badge/Android_App-Kotlin_(AGP_9.3.3)-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Android Kotlin AGP 9.3.3" />
    <img src="https://img.shields.io/badge/On--Device_AI-MobileNetV3_%2B_MediaPipe-FF6F00?style=flat-square&logo=tensorflow&logoColor=white" alt="MobileNetV3 + MediaPipe" />
    <img src="https://img.shields.io/badge/Backend-Kotlin_2.2_%2B_Spring_Boot_4-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Kotlin + Spring Boot 4" />
    <img src="https://img.shields.io/badge/Database-PostgreSQL_16%2B-336791?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL 16+" />
    <img src="https://img.shields.io/badge/Auth-JWT_%2B_BCrypt-0EA5E9?style=flat-square" alt="JWT + BCrypt" />
  </p>

  <p>
    <a href="#tong-quan">Tổng Quan</a> ·
    <a href="#tinh-nang">Tính Năng</a> ·
    <a href="#kien-truc-workflow">Kiến Trúc &amp; Workflow</a> ·
    <a href="#co-so-du-lieu">Cơ Sở Dữ Liệu</a> ·
    <a href="#api-va-quy-tac">REST API &amp; Quy Tắc</a> ·
    <a href="#cong-nghe">Công Nghệ</a> ·
    <a href="#cau-truc-thu-muc">Cấu Trúc Thư Mục</a> ·
    <a href="#trien-khai">Cài Đặt &amp; Chạy Thử</a>
  </p>
</div>

---

<a id="tong-quan"></a>
## 1. Tổng Quan & Động Lực Dự Án

Phân loại rác thải sinh hoạt tại nguồn là bước nền tảng để giảm tải bãi chôn lấp và tăng tỷ lệ tái chế, nhưng người dùng phổ thông thường gặp ba rào cản thực tế:

1. **Khó nhận biết nhóm rác chính xác:** Nhiều vật phẩm hằng ngày (nhựa, giấy dính dầu, pin cũ, rác điện tử) dễ bị phân loại nhầm lẫn vào rác sinh hoạt thông thường.
2. **Thiếu hướng dẫn xử lý cụ thể & điểm thu gom:** Người dùng không biết cách sơ chế trước khi bỏ (rửa sạch, ép dẹp, tách rác nguy hại) hoặc không tìm được điểm thu gom gần nhất.
3. **Thiếu động lực duy trì thói quen:** Việc phân loại thủ công thiếu cơ chế ghi nhận điểm thưởng thực tế và gắn kết cộng đồng.

**EcoSnap** được xây dựng theo kiến trúc **On-Device AI (Android Kotlin + MobileNetV3 + MediaPipe) + RESTful Backend (Kotlin + Spring Boot 4 + PostgreSQL 16+)** với 4 trụ cột chính:

- **Nhận diện nhanh ngay trên thiết bị:** Chạy mô hình **MobileNetV3** (đóng gói `.tflite` kèm TFLite Model Metadata) thông qua **MediaPipe Tasks Vision (`ImageClassifier`)** để phân loại 8 nhóm rác (`plastic`, `paper`, `metal`, `glass`, `organic`, `battery`, `electronics`, `general`) với độ trễ thấp, kèm hướng dẫn xử lý và cảnh báo rác nguy hại.
- **Tích điểm xanh chống gian lận:** Máy chủ khóa bi quan dòng `customers` (`FOR UPDATE`), chặn ảnh trùng toàn hệ thống (`SHA-256`), kiểm tra ngưỡng độ tin cậy (`confidence >= 0.7`), giới hạn số lượt cộng điểm mỗi ngày và ghi sổ cái điểm bất biến (`PointLedgerService` + `point_transactions`).
- **Đổi cây xanh qua đối tác bên thứ 3:** Người dùng đổi điểm lấy phiếu **QR check-in** (hiệu lực **30 ngày**, giữ chỗ tồn kho tự động; quá hạn mất mã và không hoàn điểm), mang tới điểm đối tác gần nhất (`earthdistance` + `GiST`), nhân viên đối tác quét QR + `barcode` từng chậu cây để giao cây và xuất hóa đơn minh chứng (`redemption_receipts`).
- **Active Learning cải thiện model liên tục:** Khi model nhận diện sai ngoài thực tế, người dùng gửi phản hồi (`scan_feedbacks`) → Admin kiểm duyệt nhãn chuẩn và ghi `audit_logs` → Export gói `.zip` chuẩn **ImageFolder** kèm `manifest.csv` để train lại MobileNetV3 và phát hành phiên bản mới (`model_versions`).

---

<a id="tinh-nang"></a>
## 2. Tính Năng Chính & Trạng Thái Phát Triển

| Phân Hệ | Tính Năng | Trạng Thái |
| :--- | :--- | :---: |
| **Xác Thực & Phiên (`Auth`)** | Đăng ký (`users` + `customers`, `BCrypt`), đăng nhập (nạp `partner_id`/`admin_level`), đăng xuất thu hồi `sessions` (`SHA-256`) | Đã triển khai |
| **Danh Mục & Quét Rác (`Scans`)** | `GET /categories`, upload ảnh (`≤ 5 MB`, kiểm tra magic bytes JPEG/PNG) + `model_version`, tính điểm & lịch sử/xóa mềm | Đã triển khai |
| **Đổi Cây Thưởng (`Rewards`)** | Xem danh mục cây + tồn kho khả dụng (đã trừ giữ chỗ), tìm đối tác theo khoảng cách `earth_distance`, tạo/hủy QR check-in 30 ngày, xem lịch sử sổ cái điểm | Đã triển khai |
| **Đối Tác Bên Thứ 3 (`Partner`)** | Quản lý kho cây theo `barcode`, kiểm tra QR, quét QR + `barcode` giao cây atomic và xuất hóa đơn `HD-YYYYMMDD-XXXXXX` | Đã triển khai |
| **Báo Sai & Active Learning (`Feedback` / `Models`)** | User báo nhận diện sai, Admin duyệt nhãn chuẩn + ghi `audit_logs`, export `.zip` ImageFolder + `manifest.csv`, quản lý `model_versions` | Đã triển khai |
| **Bản Đồ Điểm Thu Gom (`Map`)** | Tìm điểm thu gom rác gần nhất (`GET /collection-points`), đề xuất điểm mới (`POST /collection-points`) và Admin duyệt (`PATCH /admin/collection-points/{id}/review`) | Đã triển khai |
| **Cơ Sở Dữ Liệu (`PostgreSQL 16+`)** | **23 bảng** chuẩn 3NF + kế thừa EER + sổ cái điểm `point_transactions` + ràng buộc `CHECK`/khóa ngoại kép/Partial Index/`JSONB` + Flyway `V1`/`V2` | Đã triển khai |
| **Ứng Dụng Android (`android-app`)** | Đã cấu hình khung Gradle (`osmdroid`, `play-services-location`); đang chuyển khung Java 11 sang **Kotlin + CameraX + MediaPipe (MobileNetV3)** | Đang phát triển |
| **Mở Rộng Hồ Sơ & Cộng Đồng** | `GET/PUT /users/me`, `GET /scans/stats`, `GET /items`, `GET /leaderboard` | Kế hoạch (`TODO`) |

---

<a id="kien-truc-workflow"></a>
## 3. Kiến Trúc Hệ Thống & Luồng Nghiệp Vụ

### 3.1. Kiến Trúc Tổng Thể

```mermaid
flowchart LR
  subgraph Mobile["Android App (android-app · Kotlin)"]
    direction TB
    Cam["CameraX / Thư viện ảnh"]
    AI["MediaPipe ImageClassifier (MobileNetV3 .tflite)"]
    UI["Kotlin UI + osmdroid + Retrofit"]
    Cam --> AI --> UI
  end

  subgraph Backend["REST API (backend · Kotlin + Spring Boot 4)"]
    direction TB
    Sec["Spring Security (JwtAuthFilter + Role)"]
    Ctrl["Controllers (@RestController + Validation)"]
    Svc["Services (@Transactional + JdbcClient)"]
    Store["LocalStorage (/uploads/scans & /models)"]
    Sec --> Ctrl --> Svc --> Store
  end

  subgraph DB["Database (database · PostgreSQL 16+)"]
    direction TB
    EER["EER: users -> customers / partner_staffs / admins"]
    Core["scans, daily_scan_limits, sessions, waste_categories"]
    Reward["partners (GiST earthdistance), plants, plant_items, redemptions, receipts"]
    ML["scan_feedbacks, model_versions (Partial Index), audit_logs (JSONB)"]
  end

  subgraph Train["ML Retraining Loop (Python)"]
    direction TB
    Export["Admin Export ZIP (ImageFolder + manifest.csv)"]
    Retrain["Trộn Dataset gốc + Ảnh báo sai -> MobileNetV3 .tflite"]
    Export --> Retrain
  end

  UI -->|"HTTPS / Multipart + Bearer JWT"| Sec
  Svc -->|"JdbcClient (HikariCP)"| EER
  ML -->|"GET /api/v1/admin/dataset/export"| Export
  Retrain -.->|"POST /api/v1/admin/models (.tflite)"| Ctrl
```

### 3.2. Luồng Quét Rác & Tích Điểm Xanh (`POST /api/v1/scans`)

```mermaid
sequenceDiagram
  autonumber
  actor User as Khách Hàng (Customer)
  participant App as Android App (Kotlin + MediaPipe)
  participant API as Spring Boot API (/api/v1/scans)
  participant DB as PostgreSQL 16+ (customers + scans + point_transactions)

  User->>App: Chụp / chọn ảnh rác thải
  App->>App: Chạy MobileNetV3 qua MediaPipe -> (category_code, confidence, model_version)
  App->>API: POST /api/v1/scans (Bearer JWT, image, category_code, confidence, model_version)
  API->>API: JwtAuthFilter xác thực JWT & session chưa revoked
  API->>API: Lưu ảnh vào /uploads/scans (JPEG/PNG <= 5 MB)
  API->>DB: Khóa customers (FOR UPDATE) & đọc daily_scan_limits hôm nay
  alt confidence >= 0.7 VÀ scan_count < 5
    API->>DB: INSERT scans (points_earned = 10) + PointLedgerService (+10) & daily_scan_limits
  else confidence < 0.7 HOẶC đã đạt giới hạn ngày
    API->>DB: INSERT scans (points_earned = 0)
  end
  API-->>App: Trả về scan, image_url, total_points & daily_limit_reached
```

### 3.3. Luồng Báo Sai & Gom Dữ Liệu Train Tiếp Model (Active Learning)

1. **Báo nhận diện sai (`POST /api/v1/scans/{scanId}/feedback`):** Khi model đoán nhầm, khách hàng chọn nhãn đúng đề xuất (`suggested_category_code`) và ghi chú. Hệ thống **không sửa đè nhãn gốc** trong `scans` và **không tự cộng điểm** để tránh gian lận/nhiễu metric.
2. **Admin kiểm duyệt (`PATCH /api/v1/admin/feedbacks/{id}/review`):** Tài khoản thuộc bảng `admins` xem ảnh, duyệt `approved` (chốt `verified_category_code`) hoặc `rejected` (ảnh mờ/spam), đồng thời ghi lịch sử vào `audit_logs`.
3. **Export tập huấn luyện (`GET /api/v1/admin/dataset/export`):** Stream về file `.zip` gồm các mẫu `approved` chưa train, chia sẵn thư mục theo từng nhãn (`plastic/`, `paper/`, …) kèm `manifest.csv`.
4. **Đánh dấu batch & phát hành model (`POST /api/v1/admin/dataset/mark-trained`, `POST /api/v1/admin/models`):** Trộn ảnh mới với tập dataset gốc để fine-tune lại MobileNetV3, đánh dấu `trained_model_version` để tránh xuất trùng và cập nhật phiên bản model mới qua `GET /api/v1/models/latest`.

---

<a id="co-so-du-lieu"></a>
## 4. Đặc Tả Cơ Sở Dữ Liệu (`Flyway V1__init.sql & V2__seed_catalog.sql`)

Cơ sở dữ liệu `ecosnap` chạy trên **PostgreSQL 16+** (`UTF8`, `TIMESTAMPTZ`, `BOOLEAN`, `JSONB`) với **23 bảng** (0 trigger nghiệp vụ, chỉ 1 utility trigger `set_updated_at()`; toàn bộ giao dịch điều phối qua `@Service` kết hợp chốt chặn toàn vẹn `CHECK`, Partial Unique Index & khóa ngoại kép; xem chi tiết tại [database.md](database.md)):

| Nhóm Phân Hệ | Các Bảng Chính | Thiết Kế Nổi Bật |
| :--- | :--- | :--- |
| **Tài khoản & EER Inheritance** | `users`, `customers`, `partner_staffs`, `admins`, `sessions`, `email_codes` | Kế thừa `1–1` từ `users` (`user`/`partner`/`admin`), `uq_users_email_lower` chống trùng email khác hoa/thường, soft delete `users.deleted_at`; `customers` tách `total_points` và `lifetime_points`; `sessions.token_hash` & `email_codes` lưu hash SHA-256/HMAC. |
| **Quét Rác & Cộng Đồng** | `waste_categories`, `scans`, `daily_scan_limits`, `items`, `collection_points`, `point_categories`, `badges`, `user_badges` | 8 nhóm rác khớp `labels.txt`, `scans.image_sha256` (`UNIQUE`) chặn ảnh trùng, `GIN (pg_trgm)` trên `items`, `GiST (ll_to_earth(latitude, longitude))` trên `collection_points`. |
| **Đổi Cây & Sổ Cái Điểm** | `partners`, `plants`, `plant_items`, `redemptions`, `redemption_receipts`, `point_transactions` | `partners` có `GiST (ll_to_earth)`, `plant_items` theo `barcode`, QR check-in **30 ngày** (giữ chỗ tồn kho, quá hạn mất mã và không hoàn điểm), hóa đơn snapshot, và sổ cái bất biến `point_transactions`. |
| **Quản Trị & Active Learning** | `audit_logs`, `scan_feedbacks`, `model_versions` | `audit_logs.detail` lưu `JSONB` + `GIN`, hàng đợi duyệt dữ liệu báo sai (`pending`/`approved`/`rejected`), Partial Unique Index ép tối đa 1 bản `model_versions` active. |

---

<a id="api-va-quy-tac"></a>
## 5. Đặc Tả REST API & Quy Tắc Nghiệp Vụ

### 5.1. Danh Sách Endpoint (`/api/v1`)

| Nhóm | Method & Endpoint | Quyền | Mô Tả | Trạng Thái |
| :--- | :--- | :---: | :--- | :---: |
| **System** | `GET /health` | Public | Kiểm tra trạng thái server (`{"status":"ok"}`) | Đã có |
| **Auth** | `POST /auth/register`, `POST /auth/login` | Public | Đăng ký (`users` + `customers`) / đăng nhập | Đã có |
| **Auth** | `POST /auth/logout` | Bearer JWT | Thu hồi phiên đăng nhập hiện tại | Đã có |
| **Catalog** | `GET /categories` | Public | Lấy danh sách 8 nhóm rác và hướng dẫn xử lý | Đã có |
| **Scans** | `POST /scans` | `user` (Customer) | Upload `image`, `category_code`, `confidence`, `model_version` | Đã có |
| **Scans** | `GET /scans`, `GET /scans/{id}`, `DELETE /scans/{id}` | Bearer JWT | Lịch sử phân trang, chi tiết, xóa mềm hoàn điểm | Đã có |
| **Feedback** | `POST /scans/{scanId}/feedback`, `GET /scans/feedbacks/me` | Bearer JWT | Báo nhận diện sai & theo dõi trạng thái duyệt | Đã có |
| **Rewards** | `GET /rewards/plants`, `GET /rewards/partners`, `GET /rewards/points/history` | Bearer JWT | Danh mục cây tồn kho, đối tác gần nhất (`lat`, `lng`, `radius_km`), lịch sử biến động điểm | Đã có |
| **Rewards** | `POST/GET /rewards/redemptions`, `GET .../redemptions/{id}`, `POST .../cancel` | `user` (Customer) | Tạo QR đổi cây 30 ngày (giữ chỗ tồn kho), theo dõi & hủy phiếu | Đã có |
| **Partner** | `POST /partner/plants/items` | `partner (manager)` / `admin` | Nhập kho lô cây: server tự sinh `barcode` theo `quantity` (in nhãn Code 128 trên app) hoặc truyền `barcodes` có sẵn | Đã có |
| **Partner** | `GET/PATCH /partner/plants/items`, `GET /partner/redemptions/check` | `partner` (`manager`/`staff`) / `admin` | Xem kho cây, báo cây hỏng & kiểm tra QR tại quầy | Đã có |
| **Partner** | `POST /partner/redemptions/verify` | `partner` (`manager`/`staff`) | Quét QR + `barcode` giao cây & xuất hóa đơn | Đã có |
| **Partner** | `GET/POST /partner/staff`, `PATCH /partner/staff/{id}/status`, `PATCH /partner/profile`, `GET /partner/stats` | `partner (manager)` / `admin` | Quản lý nhân viên, giờ mở cửa & thống kê trạm | Đã có |
| **Partner** | `GET /partner/receipts/{receiptNo}` | Chủ đơn / Partner / Admin | Xem hoặc in lại hóa đơn đổi cây | Đã có |
| **Admin ML** | `GET /admin/feedbacks`, `PATCH /admin/feedbacks/{id}/review` | `admin` | Duyệt mẫu báo sai & ghi `audit_logs` | Đã có |
| **Admin ML** | `GET /admin/dataset/export`, `POST /admin/dataset/mark-trained` | `admin` | Xuất `.zip` ImageFolder + `manifest.csv` & đánh dấu đã train | Đã có |
| **Models** | `GET /models/latest` · `GET/POST /admin/models` | Public / `admin` | Lấy model active & phát hành `.tflite` mới | Đã có |
| **Mở rộng** | `GET/PUT /users/me`, `GET /scans/stats`, `/items`, `/collection-points`, `/leaderboard` | Tùy chọn | Hồ sơ, thống kê, tra cứu vật phẩm, bản đồ thu gom, xếp hạng | Kế hoạch (`TODO`) |

### 5.2. Quy Tắc Nghiệp Vụ (`backend/src/main/resources/application.yml`)

| Tham Số | Giá Trị Mặc Định | Ghi Chú |
| :--- | :---: | :--- |
| `app.scan.min-confidence` | `0.7` | Chỉ cộng điểm khi độ tin cậy MobileNetV3 $\ge 0.7$ |
| `app.scan.points-per-scan` | `10` | Số điểm cộng cho mỗi lần quét hợp lệ |
| `app.scan.daily-points-cap` | `100` | Trần điểm được cộng mỗi ngày (không giới hạn số lần quét; điểm vượt trần bị bỏ, không cộng dồn) |
| `app.scan.max-image-mb` | `5` (`5 MB`) | Dung lượng tối đa ảnh JPEG/PNG upload qua multipart |
| `app.reward.qr-valid-days` | `30` | Thời hạn hiệu lực của mã QR đổi cây tại đối tác (quá hạn mất mã, không hoàn điểm) |

---

<a id="cong-nghe"></a>
## 6. Công Nghệ Sử Dụng

| Tầng | Công Nghệ / Thư Viện | Phiên Bản |
| :--- | :--- | :--- |
| **Android App** | Android SDK (`minSdk 24`, `targetSdk 37`), Kotlin (chuyển từ khung Java 11), `osmdroid`, `play-services-location`, Material | AGP `9.3.3`, `osmdroid 6.1.18`, Material `1.14.0` |
| **On-Device AI** | **MobileNetV3** (`.tflite` + TFLite Metadata) + **MediaPipe Tasks Vision** (`ImageClassifier`) | TFLite / MediaPipe |
| **Backend API** | **Kotlin**, **Spring Boot 4** (`spring-boot-starter-webmvc`, `jdbc` / `JdbcClient`, `security`, `validation`, **Flyway**, Jackson 3 `jackson-module-kotlin`), **JJWT**, **PostgreSQL JDBC Driver**, **Testcontainers** | Kotlin `2.2.21`, Spring Boot `4.0.1`, Flyway `11.14`, JJWT `0.13.0`, Gradle `9.5.0` |
| **Database** | PostgreSQL (EER Inheritance, `unaccent` + `GIN pg_trgm`, `GiST earthdistance`, `JSONB`, Partial Unique Index, `CHECK`) | PostgreSQL `15+` (khuyến nghị `16+`) |

---

<a id="cau-truc-thu-muc"></a>
## 7. Cấu Trúc Thư Mục Dự Án

```text
ecosnap/
├── android-app/                        # Ứng dụng Android (Gradle Kotlin DSL)
│   ├── app/src/main/java/com/mobile/ecosnap/
│   ├── app/build.gradle.kts
│   └── gradle/libs.versions.toml
├── backend/                            # REST API (Kotlin + Spring Boot 4 + JdbcClient)
│   ├── build.gradle.kts                # Cấu hình Gradle, Spring Boot 4 & Kotlin 2.2
│   ├── src/main/kotlin/com/ecosnap/
│   │   ├── EcoSnapApplication.kt
│   │   ├── config/                     # AppProperties, SecurityConfig, WebMvcConfig (/uploads/**)
│   │   ├── security/                   # JwtService, JwtAuthFilter, AuthenticatedUser
│   │   ├── common/                     # ApiException, ErrorResponse, PageResponse, GlobalExceptionHandler
│   │   ├── health/                     # GET /api/v1/health
│   │   ├── auth/                       # Đăng ký, đăng nhập, đăng xuất (EER + sessions)
│   │   ├── catalog/                    # Danh mục 8 nhóm rác
│   │   ├── scan/                       # Quét rác, tính điểm, lịch sử & xóa mềm
│   │   ├── reward/                     # Đổi cây, tìm đối tác (SPATIAL), quản lý QR 28 ngày
│   │   ├── partner/                    # Kho cây barcode, xác thực QR & xuất hóa đơn
│   │   ├── feedback/                   # Báo sai, duyệt nhãn (audit_logs) & export .zip ImageFolder
│   │   ├── model/                      # Quản lý phiên bản model MobileNetV3 + MediaPipe
│   │   └── storage/                    # LocalStorageService (/uploads/scans & /uploads/models)
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── db/migration/               # Nguồn schema duy nhất (V1__init.sql, V2__seed_catalog.sql)
│   ├── src/test/kotlin/com/ecosnap/    # Unit test, @WebMvcTest & Testcontainers PostgreSQL
│   ├── uploads/                        # Thư mục lưu ảnh quét & file .tflite (không commit)
│   └── .env.example
├── database.md                         # Đặc tả chi tiết thiết kế cơ sở dữ liệu & quy tắc giao dịch
└── README.md
```

---

<a id="trien-khai"></a>
## 8. Cài Đặt & Chạy Thử

### 8.1. Yêu Cầu Môi Trường

- **JDK 21+** *(có thể dùng JBR đi kèm Android Studio)*
- **PostgreSQL 15+** *(khuyến nghị 16+; hỗ trợ sẵn trên Supabase / Neon / Render / Docker)*
- **Android Studio** *(hỗ trợ Android SDK 37)*

### 8.2. Khởi Tạo Cơ Sở Dữ Liệu

Tạo database trống để Flyway tự động chạy `V1__init.sql` (23 bảng) và `V2__seed_catalog.sql` (danh mục lõi) khi khởi động backend:

```bash
createdb -U postgres -E UTF8 ecosnap
# (Tùy chọn trên máy dev/demo: chạy backend với `--spring.profiles.active=dev` để tự tạo tài khoản & dữ liệu demo)
```

### 8.3. Cấu Hình & Chạy Backend

```bash
cd backend
cp .env.example .env
```

Cập nhật các giá trị trong `backend/.env`:

```env
PORT=3000

DB_HOST=localhost
DB_PORT=5432
DB_USER=postgres
DB_PASSWORD=mat_khau_postgres_cua_ban
DB_NAME=ecosnap
# Hoặc dùng DB_URL khi kết nối cloud (Supabase / Neon / Render):
# DB_URL=jdbc:postgresql://host:5432/ecosnap?sslmode=require

# Tối thiểu 32 ký tự cho HS256
JWT_SECRET=chuoi_bi_mat_ngau_nhien_toi_thieu_32_ky_tu
JWT_EXPIRATION_MS=604800000

# Địa chỉ điện thoại/emulator có thể truy cập để hiển thị image_url
PUBLIC_BASE_URL=http://localhost:3000
UPLOAD_DIR=./uploads
```

Chạy server và bộ kiểm thử bằng Gradle Wrapper:

```powershell
cd backend
# Nếu chưa có JAVA_HOME trên PATH, có thể trỏ tới JBR của Android Studio:
# $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

.\gradlew.bat test       # Chạy unit & controller test
.\gradlew.bat bootRun    # Khởi động server tại cổng 3000
```

*(Trên macOS/Linux dùng `./gradlew test` và `./gradlew bootRun`.)*

Kiểm tra nhanh bằng `curl`:

```bash
# Kiểm tra health
curl http://localhost:3000/api/v1/health

# Đăng ký & đăng nhập
curl -X POST http://localhost:3000/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"minh123","email":"minh@example.com","password":"matkhau123","full_name":"Nguyễn Văn Minh"}'

curl -X POST http://localhost:3000/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"minh123","password":"matkhau123"}'
```

### 8.4. Kết Nối Từ Ứng Dụng Android

Mở thư mục `android-app/` bằng **Android Studio**, đồng bộ Gradle và cấu hình Base URL tương ứng với môi trường chạy thử:

| Môi Trường | Base URL | Lưu Ý |
| :--- | :--- | :--- |
| **Android Emulator** | `http://10.0.2.2:3000/api/v1/` | `10.0.2.2` trỏ về `localhost` máy host |
| **Thiết bị thật (cùng Wi-Fi)** | `http://<IP-LAN-máy-tính>:3000/api/v1/` | Cần cấu hình `network_security_config` nếu dùng HTTP |
| **ngrok (HTTPS)** | `https://<subdomain>.ngrok-free.app/api/v1/` | Cập nhật `PUBLIC_BASE_URL` trong `.env` khớp URL này |
