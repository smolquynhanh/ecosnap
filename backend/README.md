# EcoSnap Backend (Kotlin + Spring Boot 4 + MySQL 8)

REST API cho ứng dụng **EcoSnap**, viết bằng **Kotlin + Spring Boot 4 (`JdbcClient`)** và **MySQL 8** (hỗ trợ kiến trúc kế thừa EER `users -> customers / partner_staffs / admins`).

## Các phân hệ đã triển khai
- **Xác thực (`auth`):** Đăng ký (`users` + `customers`), đăng nhập, đăng xuất thu hồi phiên (`sessions.token_hash` SHA-256).
- **Quét rác (`scan`):** Upload ảnh + kết quả từ MobileNetV3 + MediaPipe (`category_code`, `confidence`, `model_version`), khóa `customers` chống vượt giới hạn ngày.
- **Đổi cây bên thứ 3 (`reward` & `partner`):** Danh mục cây tồn kho, tìm điểm đối tác gần nhất (`ST_Distance_Sphere`), sinh QR check-in hiệu lực 28 ngày, hủy phiếu hoàn điểm, kiểm tra/xuất kho cây theo `barcode` riêng và in hóa đơn minh chứng (`HD-YYYYMMDD-XXXXXX`).
- **Active Learning (`feedback` & `model`):** Khách hàng báo nhận diện sai (`POST /api/v1/scans/{id}/feedback`), Admin duyệt nhãn chuẩn + ghi `audit_logs`, export `.zip` chuẩn thư mục **ImageFolder** kèm `manifest.csv` để train lại MobileNetV3, đánh dấu batch đã train và quản lý `model_versions`.

## Cấu trúc

```text
backend/
├── build.gradle.kts
├── src/main/kotlin/com/ecosnap/
│   ├── EcoSnapApplication.kt
│   ├── config/        # AppProperties, SecurityConfig, WebMvcConfig (/uploads/**)
│   ├── common/        # ApiException, ErrorResponse, PageResponse, GlobalExceptionHandler
│   ├── security/      # JwtService, JwtAuthFilter, AuthenticatedUser
│   ├── health/        # GET /api/v1/health
│   ├── auth/          # /api/v1/auth/{register,login,logout}
│   ├── catalog/       # GET /api/v1/categories
│   ├── scan/          # /api/v1/scans (create, list, detail, soft-delete)
│   ├── reward/        # /api/v1/rewards/{plants,partners,redemptions}
│   ├── partner/       # /api/v1/partner/{plants/items,redemptions,receipts}
│   ├── feedback/      # FeedbackController, AdminFeedbackController, DatasetExportService
│   ├── model/         # /api/v1/models/latest & /api/v1/admin/models
│   └── storage/       # LocalStorageService (lưu ảnh /uploads/scans & file .tflite)
├── src/main/resources/application.yml
├── uploads/           # Ảnh upload và file .tflite (không commit)
└── .env.example
```

## Chạy thử

1. Cài **JDK 21+** (hoặc dùng JBR đi kèm Android Studio) và **MySQL 8.0+**.
2. Khởi tạo database (từ thư mục gốc repo):
   ```bash
   mysql -u root -p < database/schema.sql
   mysql -u root -p < database/seed.sql
   ```
   *(Nếu đã có database 19 bảng EER từ trước, chạy thêm: `mysql -u root -p ecosnap < database/migrations/001_add_feedback_and_models.sql`)*
3. Tạo file `.env` trong `backend/`:
   ```bash
   cp .env.example .env
   ```
   Cập nhật `DB_PASSWORD`, `JWT_SECRET` (tối thiểu 32 ký tự), và `PUBLIC_BASE_URL`.
4. Chạy backend và test:
   ```bash
   cd backend
   ./gradlew bootRun      # Windows PowerShell: .\gradlew.bat bootRun
   ./gradlew test         # Chạy bộ unit & controller test
   ```
5. Kiểm tra: `GET http://localhost:3000/api/v1/health` → `{"status":"ok"}`.
