<div align="center">
  <h1>EcoSnap</h1>
  <p><strong>Ứng Dụng Di Động Nhận Diện &amp; Phân Loại Rác Thải Sinh Hoạt Thông Minh Trên Thiết Bị</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-minSdk_24_%7C_targetSdk_37-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android minSdk 24 targetSdk 37" />
    <img src="https://img.shields.io/badge/Java-11_(AGP_9.3.3)-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 11 AGP 9.3.3" />
    <img src="https://img.shields.io/badge/On--Device_AI-TensorFlow_Lite-FF6F00?style=flat-square&logo=tensorflow&logoColor=white" alt="TensorFlow Lite" />
    <img src="https://img.shields.io/badge/Backend-Node.js_18%2B_%2B_Express_4-339933?style=flat-square&logo=nodedotjs&logoColor=white" alt="Node.js 18+ Express 4" />
    <img src="https://img.shields.io/badge/Database-MySQL_8_(InnoDB)-4479A1?style=flat-square&logo=mysql&logoColor=white" alt="MySQL 8" />
    <img src="https://img.shields.io/badge/Auth-JWT_%2B_bcrypt-0EA5E9?style=flat-square" alt="JWT + bcrypt" />
  </p>

  <p>
    <a href="#tong-quan">Tổng Quan</a> ·
    <a href="#tinh-nang">Tính Năng</a> ·
    <a href="#kien-truc-workflow">Kiến Trúc &amp; Workflow</a> ·
    <a href="#co-so-du-lieu">Cơ Sở Dữ Liệu</a> ·
    <a href="#api-va-quy-tac">REST API &amp; Quy Tắc Điểm</a> ·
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
2. **Thiếu hướng dẫn xử lý cụ thể & điểm thu gom:** Người dùng không biết cách sơ chế trước khi bỏ (rửa sạch, ép dẹp, tách rác nguy hại) hoặc không tìm được điểm thu gom tái chế gần nhất.
3. **Thiếu động lực duy trì thói quen:** Việc phân loại thủ công thiếu cơ chế ghi nhận, thống kê tác động cá nhân và tương tác cộng đồng.

**EcoSnap** được xây dựng theo mô hình **Client-Side AI + RESTful Backend**, kết hợp ứng dụng Android chạy mô hình **TensorFlow Lite** trực tiếp trên thiết bị (on-device inference) cùng hệ thống máy chủ **Node.js (Express) + MySQL**:

- **Nhận diện nhanh trên thiết bị:** Phân loại 8 nhóm rác (`plastic`, `paper`, `metal`, `glass`, `organic`, `battery`, `electronics`, `general`) ngay trên điện thoại với độ trễ thấp, kèm hướng dẫn xử lý chi tiết và cảnh báo rác nguy hại.
- **Tích điểm xanh có kiểm soát chống gian lận:** Máy chủ áp dụng ngưỡng độ tin cậy (`confidence >= 0.7`), giới hạn số lượt cộng điểm mỗi ngày (`5` lượt/ngày) và tự động đồng bộ điểm qua SQL Triggers (`trg_scan_insert`, `trg_scan_soft_delete`).
- **Mở rộng hệ sinh thái cộng đồng:** Thiết kế sẵn lược đồ dữ liệu cho tra cứu vật phẩm (`FULLTEXT` search), bản đồ điểm thu gom (`SPATIAL INDEX SRID 4326`), bảng xếp hạng và huy hiệu thành tích (`badges`).

---

<a id="tinh-nang"></a>
## 2. Tính Năng Chính & Trạng Thái Phát Triển

| Phân Hệ | Tính Năng | Trạng Thái |
| :--- | :--- | :---: |
| **Xác Thực & Phiên (`Auth`)** | Đăng ký (`bcrypt`), đăng nhập (`JWT`), đăng xuất thu hồi phiên (`sessions.token_hash` SHA-256) | Đã triển khai |
| **Quét & Lưu Lịch Sử (`Scans`)** | Tải ảnh (`Multer`, tối đa `5 MB`), kiểm tra danh mục, tính điểm xanh theo ngưỡng & giới hạn ngày | Đã triển khai |
| **Cơ Sở Dữ Liệu (`MySQL`)** | 10 bảng chuẩn hóa + 2 trigger tự động cộng/trừ điểm + dữ liệu mẫu 8 nhóm rác & 7 huy hiệu | Đã triển khai |
| **Ứng Dụng Android (`android-app`)** | Khung ứng dụng Android (Material Design, Java 11), tích hợp TFLite & Retrofit gọi API | Đang phát triển |
| **Danh Mục, Tra Cứu & Cộng Đồng** | `GET /users/me`, `GET /categories`, `GET /scans`, `GET /items`, `GET /collection-points`, `GET /leaderboard` | Kế hoạch (`TODO`) |

---

<a id="kien-truc-workflow"></a>
## 3. Kiến Trúc Hệ Thống & Luồng Nghiệp Vụ

### 3.1. Kiến Trúc Tổng Thể (3 Tầng)

```mermaid
flowchart LR
  subgraph Mobile["Ứng Dụng Android (android-app)"]
    direction TB
    Cam["Camera / Thư viện ảnh"]
    TFLite["TensorFlow Lite (On-Device Inference)"]
    UI["Material UI + Retrofit Client"]
    Cam --> TFLite --> UI
  end

  subgraph Backend["REST API Server (backend - Node.js + Express)"]
    direction TB
    Routes["Routes (/api/v1/*)"]
    AuthMW["Middleware: JWT Auth + Multer Upload"]
    Ctrl["Controllers & Services"]
    Storage["Lưu trữ ảnh cục bộ (/uploads)"]
    Routes --> AuthMW --> Ctrl --> Storage
  end

  subgraph DB["Cơ Sở Dữ Liệu (database - MySQL 8)"]
    direction TB
    Tables["users, sessions, scans, waste_categories"]
    Limits["daily_scan_limits, badges, user_badges"]
    Geo["items (FULLTEXT), collection_points (SPATIAL)"]
    Triggers["Triggers: trg_scan_insert / trg_scan_soft_delete"]
  end

  UI -->|"HTTPS / Multipart + Bearer JWT"| Routes
  Ctrl -->|"mysql2 Connection Pool"| Tables
  Tables --> Triggers
```

### 3.2. Luồng Quét Rác & Tích Điểm Xanh (`POST /api/v1/scans`)

```mermaid
sequenceDiagram
  autonumber
  actor User as Người Dùng
  participant App as Android App (TFLite)
  participant API as Express API (/api/v1/scans)
  participant DB as MySQL (scans + Triggers)

  User->>App: Chụp / chọn ảnh rác thải
  App->>App: Chạy mô hình TFLite -> (category_code, confidence)
  App->>API: POST /api/v1/scans (Bearer JWT, image, category_code, confidence)
  API->>API: Xác thực JWT & kiểm tra phiên chưa bị thu hồi
  API->>API: Lưu ảnh vào /uploads (giới hạn <= 5 MB)
  API->>DB: Kiểm tra waste_categories & daily_scan_limits hôm nay
  alt confidence >= 0.7 VÀ scan_count < 5
    API->>DB: INSERT scans (points_earned = 10)
    DB-->>DB: Trigger trg_scan_insert cộng +10 vào users.total_points & cập nhật daily_scan_limits
  else confidence < 0.7 HOẶC đã đạt giới hạn ngày
    API->>DB: INSERT scans (points_earned = 0)
  end
  API-->>App: Trả về kết quả quét, image_url, points_earned & daily_limit_reached
```

---

<a id="co-so-du-lieu"></a>
## 4. Đặc Tả Cơ Sở Dữ Liệu (`database/schema.sql`)

Cơ sở dữ liệu `ecosnap` sử dụng bảng mã `utf8mb4_unicode_ci` với **10 bảng** và **2 SQL Trigger** tự động bảo toàn tính nhất quán điểm số:

| Bảng | Vai Trò & Thiết Kế Chính |
| :--- | :--- |
| **`users`** | Thông tin tài khoản, `password_hash` (`bcrypt`), `role` (`user`/`admin`), `total_points` có chỉ mục giảm dần phục vụ bảng xếp hạng. |
| **`sessions`** | Quản lý phiên đăng nhập theo `token_hash` (SHA-256 của JWT) hỗ trợ thu hồi (`revoked`) khi đăng xuất. |
| **`waste_categories`** | 8 nhóm rác chuẩn khớp nhãn TFLite (`plastic`, `paper`, `metal`, `glass`, `organic`, `battery`, `electronics`, `general`), phân nhóm `official_group` (`recyclable`/`food`/`other`), cờ `is_hazardous` và `disposal_guide`. |
| **`scans`** | Lưu lịch sử quét (`confidence`, `image_path`, `points_earned`) hỗ trợ xóa mềm (`deleted_at`). |
| **`daily_scan_limits`** | Theo dõi `scan_count` và `points_today` theo khóa chính `(user_id, scan_date)`. |
| **`items`** | Danh mục vật phẩm mẫu hỗ trợ tìm kiếm toàn văn `FULLTEXT INDEX (name, keywords)`. |
| **`collection_points` & `point_categories`** | Điểm thu gom tái chế với kiểu hình học `POINT SRID 4326` (`SPATIAL INDEX`) và trạng thái duyệt (`pending`/`approved`/`rejected`). |
| **`badges` & `user_badges`** | Hệ thống 7 huy hiệu theo mốc `total_scans`, `total_points`, `streak_days`, `category_scans`. |

- **SQL Triggers:** `trg_scan_insert` tự động cộng `points_earned` vào `users.total_points` và upsert `daily_scan_limits`; `trg_scan_soft_delete` tự động trừ điểm an toàn (`GREATEST(0, ...)`) khi bản ghi quét bị xóa mềm.

---

<a id="api-va-quy-tac"></a>
## 5. Đặc Tả REST API & Quy Tắc Điểm Xanh

### 5.1. Danh Sách Endpoint (`/api/v1`)

| Phương Thức | Đường Dẫn | Xác Thực | Mô Tả | Trạng Thái |
| :--- | :--- | :---: | :--- | :---: |
| `GET` | `/health` | Không | Kiểm tra trạng thái máy chủ (`{"status":"ok"}`) | Đã có |
| `POST` | `/auth/register` | Không | Đăng ký tài khoản mới (`username`, `email`, `password`, `full_name`) | Đã có |
| `POST` | `/auth/login` | Không | Đăng nhập, trả về JWT và thông tin người dùng | Đã có |
| `POST` | `/auth/logout` | Bearer JWT | Thu hồi phiên đăng nhập hiện tại | Đã có |
| `POST` | `/scans` | Bearer JWT | Upload ảnh (`image`), `category_code`, `confidence` và tính điểm xanh | Đã có |
| `GET` / `PUT` | `/users/me` | Bearer JWT | Xem / cập nhật hồ sơ cá nhân | Kế hoạch (`P0`) |
| `GET` | `/categories` | Không | Lấy danh sách nhóm rác và hướng dẫn xử lý | Kế hoạch (`P0`) |
| `GET` / `DELETE` | `/scans`, `/scans/:id`, `/scans/stats` | Bearer JWT | Lịch sử quét phân trang, chi tiết, xóa mềm, thống kê | Kế hoạch (`P0–P2`) |
| `GET` / `POST` | `/items`, `/collection-points`, `/leaderboard` | Tùy chọn | Tra cứu vật phẩm, bản đồ điểm thu gom, bảng xếp hạng | Kế hoạch (`P1–P2`) |

### 5.2. Quy Tắc Điểm Xanh (`backend/src/config/env.js`)

| Tham Số | Giá Trị Mặc Định | Ghi Chú |
| :--- | :---: | :--- |
| `minConfidence` | `0.7` | Chỉ cộng điểm khi độ tin cậy TFLite $\ge 0.7$ |
| `pointsPerScan` | `10` | Số điểm cộng cho mỗi lần quét hợp lệ |
| `dailyScanLimit` | `5` | Số lần quét được cộng điểm tối đa mỗi ngày |
| `maxImageMb` | `5 MB` | Dung lượng tối đa của ảnh upload qua `Multer` |

---

<a id="cong-nghe"></a>
## 6. Công Nghệ Sử Dụng

| Tầng | Công Nghệ / Thư Viện | Phiên Bản |
| :--- | :--- | :--- |
| **Android App** | Android SDK (`minSdk 24`, `targetSdk 37`), Java 11, AGP, AppCompat, Material, ConstraintLayout | AGP `9.3.3`, Material `1.14.0` |
| **Backend API** | Node.js, Express, `mysql2`, `jsonwebtoken`, `bcryptjs`, `multer`, `cors`, `dotenv` | Node `>= 18`, Express `^4.19.2` |
| **Database** | MySQL (InnoDB, `FULLTEXT`, `SPATIAL SRID 4326`, Triggers) | MySQL `8.0+` |

---

<a id="cau-truc-thu-muc"></a>
## 7. Cấu Trúc Thư Mục Dự Án

```text
ecosnap/
├── android-app/                  # Ứng dụng Android (Gradle Kotlin DSL, Java 11)
│   ├── app/src/main/java/com/mobile/ecosnap/
│   ├── app/build.gradle.kts
│   └── gradle/libs.versions.toml
├── backend/                      # REST API (Node.js + Express + MySQL)
│   ├── src/
│   │   ├── config/               # env.js (biến môi trường + quy tắc điểm), db.js (MySQL pool)
│   │   ├── controllers/          # auth.controller.js, scan.controller.js
│   │   ├── middleware/           # auth.js (JWT), upload.js (Multer), errorHandler.js
│   │   ├── routes/               # index.js, auth.routes.js, scan.routes.js
│   │   ├── services/             # auth.service.js, scan.service.js, storage.service.js
│   │   ├── utils/                # asyncHandler.js, httpError.js
│   │   ├── app.js                # Cấu hình Express, static /uploads, /api/v1
│   │   └── server.js             # Entrypoint khởi động server
│   ├── uploads/                  # Thư mục lưu ảnh quét (không commit)
│   ├── .env.example              # Mẫu cấu hình biến môi trường
│   └── package.json
├── database/
│   ├── schema.sql                # Khởi tạo bảng, chỉ mục và triggers
│   └── seed.sql                  # Dữ liệu mẫu (8 nhóm rác, admin, 7 huy hiệu)
└── README.md
```

---

<a id="trien-khai"></a>
## 8. Cài Đặt & Chạy Thử

### 8.1. Yêu Cầu Môi Trường

- **Node.js** `18+` & **npm**
- **MySQL** `8.0+`
- **Android Studio** (hỗ trợ JDK 11+ & Android SDK 37)

### 8.2. Khởi Tạo Cơ Sở Dữ Liệu

Từ thư mục gốc của repository:

```bash
mysql -u root -p < database/schema.sql
mysql -u root -p < database/seed.sql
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
DB_PORT=3306
DB_USER=root
DB_PASSWORD=mat_khau_mysql_cua_ban
DB_NAME=ecosnap

JWT_SECRET=chuoi_bi_mat_ngau_nhien_dai
JWT_EXPIRES_IN=7d

# Địa chỉ điện thoại/emulator có thể truy cập để hiển thị image_url
PUBLIC_BASE_URL=http://localhost:3000
```

Cài đặt phụ thuộc và chạy server:

```bash
npm install
npm run dev
```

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
