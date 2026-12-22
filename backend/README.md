# EcoSnap Backend (Kotlin + Spring Boot 4 + PostgreSQL 16+)

REST API và website quản trị cho ứng dụng **EcoSnap**. Viết bằng **Kotlin 2.2 + Spring Boot 4 (`JdbcClient`, không dùng JPA)**, cơ sở dữ liệu **PostgreSQL 16+** với kế thừa EER `users → customers / partner_staffs / admins`. Tổng quan dự án: [`../README.md`](../README.md) · Thiết kế DB: [`../database.md`](../database.md).

## Các phân hệ

| Package | Chức năng |
| :--- | :--- |
| `auth` | Đăng ký + xác nhận email bằng OTP, đăng nhập (JWT), đăng xuất thu hồi phiên (`sessions.token_hash` SHA-256), quên/đặt lại mật khẩu, hồ sơ và ảnh đại diện. |
| `scan`, `ledger` | Nhận ảnh + kết quả từ MobileNetV3/MediaPipe (`category_code`, `confidence`, `model_version`, `confirmed`, `predicted_category_code`), chặn ảnh trùng (`SHA-256`), áp trần điểm/ngày, ghi sổ cái `point_transactions` qua `PointLedgerService`. |
| `catalog` | Danh mục 8 nhóm rác (`/categories`) và tra cứu vật phẩm không dấu (`/items`). |
| `reward`, `partner` | Danh mục cây + tồn kho khả dụng, đối tác gần nhất (`earthdistance` + `GiST`), phiếu QR 30 ngày, hủy hoàn điểm, quét QR + `barcode` giao cây, hóa đơn `HD-YYYYMMDD-XXXXXX`, quản lý kho/nhân sự/thống kê trạm. |
| `map` | Điểm thu gom: tìm theo vị trí/từ khóa, người dùng đề xuất, admin duyệt/xóa. |
| `feedback`, `model` | Báo nhận diện sai, admin duyệt nhãn + `audit_logs`, export `.zip` ImageFolder + `manifest.csv`, đánh dấu đã train, quản lý `model_versions` và phát hành `.tflite`. |
| `admin`, `portal` | API quản trị (người dùng, cửa hàng, cây, điểm thu gom, thống kê, nhật ký email) và các API mở rộng cho app (chi tiết cây, thống kê đối tác…); trình duyệt dữ liệu chỉ-đọc. |
| `mail`, `storage` | Gửi OTP/mã QR qua SMTP (kèm sinh QR bằng ZXing) và lưu file trong `/uploads`. |

Danh sách endpoint đầy đủ và quyền truy cập: mục *REST API* của [`../README.md`](../README.md#api). Quyền khai báo tập trung ở `config/SecurityConfig.kt`.

## Cấu trúc

```text
backend/
├── build.gradle.kts
├── Dockerfile                         # Multi-stage, JRE 21, user không phải root, HEALTHCHECK
├── .env.example
├── src/main/kotlin/com/ecosnap/
│   ├── EcoSnapApplication.kt
│   ├── config/        # AppProperties, SecurityConfig, WebMvcConfig, CloudDatabaseUrlPostProcessor, PlaceholderPasswordMigrator (demo bootstrap)
│   ├── common/        # ApiException, ErrorResponse, PageResponse, GlobalExceptionHandler
│   ├── security/      # JwtService, JwtAuthFilter, AuthenticatedUser, OtpHasher
│   ├── health/ auth/ catalog/ scan/ ledger/ reward/ partner/ map/
│   ├── feedback/ model/ storage/ mail/ admin/ portal/
├── src/main/resources/
│   ├── application.yml, application-dev.yml, application-prod.yml
│   ├── db/migration/                  # V1–V4
│   └── static/admin/                  # Website quản trị (HTML/CSS/JS thuần)
├── src/test/kotlin/                   # Unit, @WebMvcTest, Testcontainers PostgreSQL
└── uploads/                           # scans/, avatars/, models/ (không commit)
```

## Chạy thử

1. Cài **JDK 21+** (hoặc dùng JBR của Android Studio) và **PostgreSQL 15+** (khuyến nghị 16+), hoặc dùng Docker (xem bên dưới).
2. Tạo database trống, Flyway sẽ tự chạy V1–V4 khi khởi động:
   ```bash
   createdb -U postgres -E UTF8 ecosnap
   ```
3. Tạo cấu hình:
   ```bash
   cp .env.example .env     # điền DB_PASSWORD, JWT_SECRET (>= 32 ký tự), PUBLIC_BASE_URL
   ```
4. Chạy:
   ```bash
   ./gradlew bootRun                                          # Windows: .\gradlew.bat bootRun
   ./gradlew bootRun --args="--spring.profiles.active=dev"    # kèm dữ liệu & tài khoản demo
   ./gradlew test
   ```
5. Kiểm tra: `GET http://localhost:3000/api/v1/health` → `{"status":"ok"}`.

> `PostgresIntegrationTest` dùng **Testcontainers PostgreSQL** và tự bỏ qua (`disabledWithoutDocker`) khi máy không có Docker; các test còn lại chạy không cần DB. Tài khoản demo (profile `dev`): xem [`../database.md`](../database.md#tai-khoan-demo).

### Docker (PostgreSQL + backend)

Từ thư mục gốc repo:

```bash
docker compose up -d --build        # DEMO_BOOTSTRAP=true để tạo dữ liệu demo
docker compose stop                 # dừng nhưng giữ dữ liệu
```

PostgreSQL được publish ở cổng `5433` của máy host. Nếu đặt `DATABASE_URL`, backend ưu tiên DB đó thay cho container.

## Cấu hình (biến môi trường)

Đọc từ môi trường hoặc `backend/.env` (`spring.config.import: optional:file:.env[.properties]`).

| Biến | Mặc định | Ý nghĩa |
| :--- | :--- | :--- |
| `PORT` | `3000` | Cổng HTTP |
| `DATABASE_URL` / `DB_URL` | — | Chuỗi kết nối cloud (Neon…); nếu không đặt thì dùng `DB_HOST/PORT/NAME/USER/PASSWORD` |
| `JWT_SECRET` | chuỗi dev | **Bắt buộc đổi** trên production (>= 32 byte). Cũng là khóa băm OTP, đổi sẽ làm OTP đang chờ mất hiệu lực |
| `JWT_EXPIRATION_MS` | `604800000` | Hạn JWT (7 ngày) |
| `PUBLIC_BASE_URL` | `http://localhost:3000` | Gốc URL dùng tạo `image_url`; phải truy cập được từ điện thoại |
| `UPLOAD_DIR` | `./uploads` | Nơi lưu ảnh quét, avatar, file `.tflite` |
| `CORS_ALLOWED_ORIGINS` | `*` | Danh sách origin cho phép |
| `DEMO_BOOTSTRAP` | `false` | `true` để tạo tài khoản/dữ liệu demo (không dùng trên production) |
| `INITIAL_ADMIN_EMAIL`, `INITIAL_ADMIN_PASSWORD` | trống | Tạo admin đầu tiên khi triển khai thật (tùy chọn `INITIAL_ADMIN_USERNAME`, `INITIAL_ADMIN_FULL_NAME`) |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | Gmail SMTP `587` | Gửi OTP/mã QR. Để trống `MAIL_USERNAME` khi chạy thử: OTP chỉ in ra console server |
| `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE` | `5`, `0` | Chỉ profile `prod` |

Quy tắc nghiệp vụ (`app.scan.*`, `app.reward.*`) đặt trong `application.yml`: `min-confidence 0.85`, `points-per-scan 10` (dự phòng), `daily-points-cap 100`, `max-image-mb 8`, `qr-valid-days 30`.

### Profile

| Profile | Dùng khi | Khác biệt |
| :--- | :--- | :--- |
| *(mặc định)* | Máy dev/CI | Không tạo dữ liệu demo |
| `dev` | Máy phát triển/demo | `app.demo-bootstrap=true` |
| `prod` | EC2 + Neon | Pool Hikari nhỏ (`maximum-pool-size 5`, `minimum-idle 0`, `idle-timeout 30s`, `connection-timeout 30s`) để Neon scale-to-zero và chịu được cold start |

## Website quản trị (`/admin/`)

Giao diện tĩnh (HTML, CSS, JavaScript thuần, có Content-Security-Policy chặt) tại `src/main/resources/static/admin`, đóng gói chung trong file JAR và gọi các API `/api/v1/admin/**`. Không cần build hay deploy riêng.

- Local: `http://localhost:3000/admin/` · Production: `https://ecosnap-project.duckdns.org/admin/`.
- Chỉ tài khoản `role = admin` đăng nhập được; server vẫn kiểm tra quyền ở từng API (trang tĩnh là public, dữ liệu thì không).
- Mục: **Tổng quan, Người dùng, Cửa hàng đối tác, Cây xanh, Điểm thu gom, Phản hồi AI, Model AI, Cơ sở dữ liệu**.
- Bảng **Người dùng** sắp xếp theo điểm, ngày tạo và lọc theo trạng thái ngay ở tiêu đề cột (`GET /admin/users?sort=points|created_at&order=asc|desc&is_active=true|false`).
- Có 2 giao diện như app (Mặc định, Giáng sinh), chọn ở cuối thanh bên; chế độ tự động bật Giáng sinh từ 01/12 đến 31/12.
- Logo và hình nền trong `static/admin/assets` là bản sao từ [`assets/`](../assets/README.md) ở gốc repo; sửa ở đó rồi chạy `python assets/sync.py`.
- Mục **Cơ sở dữ liệu** (`GET /api/v1/admin/database/tables[/{table}]`) là chỉ-đọc và che mật khẩu, token, OTP, mã QR.

## Triển khai

CI/CD ở `.github/workflows/deploy.yml`: push vào `main` có thay đổi trong `backend/**` → build image → đẩy lên `ghcr.io/smolquynhanh/ecosnap-backend:latest` → SSH vào EC2 và chạy `docker compose -f docker-compose.prod.yml pull && up -d`. Caddy (xem `../Caddyfile`) cấp HTTPS cho `ecosnap-project.duckdns.org`. Cần các secret `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`. Tổng hợp quy trình ở mục *Triển Khai* của [`../README.md`](../README.md#trien-khai).
