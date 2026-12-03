# EcoSnap – Tài Liệu Thiết Kế Cơ Sở Dữ Liệu (`database/`)

> **Hệ quản trị:** MySQL `8.0+` (`InnoDB`, `utf8mb4_unicode_ci`) · **Quy mô:** **19 bảng** · **4 SQL Triggers** · **Chuẩn 3NF + Mô hình kế thừa EER**

Tài liệu này mô tả chi tiết cấu trúc cơ sở dữ liệu, các phân hệ chức năng, quy tắc toàn vẹn dữ liệu và cách khởi tạo database cho hệ thống **EcoSnap**.

---

## Mục Lục

1. [Tổng Quan Kiến Trúc Dữ Liệu](#1-tong-quan)
2. [Sơ Đồ Quan Hệ Thực Thể (ERD)](#2-erd)
3. [Chi Tiết Các Phân Hệ & Đặc Tả Bảng](#3-phan-he)
   - [3.1. Tài khoản, Kế thừa EER & Phiên đăng nhập](#31-tai-khoan)
   - [3.2. Quét rác, Tích điểm & Huy hiệu](#32-quet-rac)
   - [3.3. Tra cứu vật phẩm & Bản đồ điểm thu gom](#33-ban-do)
   - [3.4. Đổi cây thưởng qua Bên thứ 3 (QR + Barcode + Hóa đơn)](#34-doi-thuong)
   - [3.5. Quản trị & Nhật ký kiểm toán (`audit_logs`)](#35-audit)
4. [SQL Triggers & Ràng Buộc Toàn Vẹn](#4-triggers)
5. [Luồng Nghiệp Vụ Trọng Tâm](#5-luong-nghiep-vu)
6. [Dữ Liệu Mẫu Mặc Định (`seed.sql`)](#6-seed-data)
7. [Hướng Dẫn Khởi Tạo & Bảo Trì](#7-huong-dan)

---

<a id="1-tong-quan"></a>
## 1. Tổng Quan Kiến Trúc Dữ Liệu

Cơ sở dữ liệu `ecosnap` phục vụ đồng thời **3 nhóm người dùng** (Khách hàng dùng app Android, Nhân viên đối tác bên thứ 3 tại điểm đổi cây, Quản trị viên hệ thống) với các kỹ thuật thiết kế chính:

- **Kế thừa Cha–Con (EER Specialization / Class Table Inheritance):** Bảng cha `users` giữ thông tin xác thực chung; 3 bảng con `customers`, `partner_staffs`, `admins` kế thừa `1–1` qua khóa chính chia sẻ `user_id` (`PK, FK`). Thiết kế này loại bỏ các cột `NULL` dư thừa và ép đúng vai trò bằng khóa ngoại ngay ở tầng DB.
- **Tự động đồng bộ điểm số bằng Triggers:** Điểm tích lũy `customers.total_points` và bảng chống cày điểm `daily_scan_limits` được tự động cập nhật bởi SQL Triggers kết hợp ràng buộc `CHECK (total_points >= 0)`.
- **Truy vấn địa lý tốc độ cao:** Lưu tọa độ dưới dạng `POINT SRID 4326` kèm `SPATIAL INDEX` cho cả điểm thu gom rác (`collection_points`) lẫn đối tác đổi cây (`partners`).
- **Tìm kiếm toàn văn & Xóa mềm:** Bảng `items` dùng `FULLTEXT INDEX` hỗ trợ tra cứu nhanh; bảng `scans` hỗ trợ xóa mềm (`deleted_at`) để bảo toàn dữ liệu thống kê và rollback điểm.
- **Giao dịch đổi cây bất biến (Audit-safe):** Từng chậu cây tại đối tác được định danh bằng `barcode` riêng (`plant_items`); mỗi lượt đổi dùng `qr_token` một lần (hiệu lực **28 ngày**) và xuất hóa đơn lưu snapshot (`redemption_receipts`).

---

<a id="2-erd"></a>
## 2. Sơ Đồ Quan Hệ Thực Thể (ERD)

```mermaid
erDiagram
    USERS ||--o| CUSTOMERS : "ke thua - khach hang"
    USERS ||--o| PARTNER_STAFFS : "ke thua - nhan vien"
    USERS ||--o| ADMINS : "ke thua - quan tri"
    USERS ||--o{ SESSIONS : "dang nhap"

    PARTNERS ||--o{ PARTNER_STAFFS : "quan ly nhan vien"
    PARTNERS ||--o{ PLANT_ITEMS : "quan ly kho"
    PARTNERS |o--o{ REDEMPTIONS : "tiep nhan doi"
    PARTNERS ||--o{ REDEMPTION_RECEIPTS : "phat hanh"

    CUSTOMERS ||--o{ SCANS : "thuc hien"
    CUSTOMERS ||--o{ DAILY_SCAN_LIMITS : "gioi han ngay"
    CUSTOMERS |o--o{ COLLECTION_POINTS : "de xuat"
    CUSTOMERS ||--o{ USER_BADGES : "dat duoc"
    CUSTOMERS ||--o{ REDEMPTIONS : "tao phieu doi"
    CUSTOMERS ||--o{ REDEMPTION_RECEIPTS : "nhan hoa don"

    PARTNER_STAFFS |o--o{ REDEMPTIONS : "xac thuc QR"
    PARTNER_STAFFS ||--o{ REDEMPTION_RECEIPTS : "nhan vien xuat"

    ADMINS |o--o{ COLLECTION_POINTS : "duyet"
    ADMINS ||--o{ AUDIT_LOGS : "ghi nhat ky"

    WASTE_CATEGORIES ||--o{ SCANS : "phan loai"
    WASTE_CATEGORIES ||--o{ ITEMS : "gom"
    WASTE_CATEGORIES ||--o{ POINT_CATEGORIES : "duoc tiep nhan"

    COLLECTION_POINTS ||--o{ POINT_CATEGORIES : "tiep nhan"
    BADGES ||--o{ USER_BADGES : "duoc trao"

    PLANTS ||--o{ PLANT_ITEMS : "co chau cay"
    PLANTS ||--o{ REDEMPTIONS : "duoc chon doi"

    PLANT_ITEMS |o--o| REDEMPTIONS : "trao kem barcode"
    PLANT_ITEMS ||--o{ REDEMPTION_RECEIPTS : "ghi nhan cay"
    REDEMPTIONS ||--o| REDEMPTION_RECEIPTS : "xuat hoa don"

    PARTNERS {
        int id PK
        varchar code UK
        varchar name
        varchar address
        varchar phone
        double latitude
        double longitude
        point location
        time opens_at
        time closes_at
        varchar open_days
        tinyint is_active
        datetime created_at
        datetime updated_at
    }

    USERS {
        int id PK
        varchar username UK
        varchar email UK
        varchar password_hash
        varchar full_name
        varchar avatar_url
        enum role "user | partner | admin"
        tinyint is_active
        datetime created_at
        datetime updated_at
    }

    CUSTOMERS {
        int user_id PK,FK
        int total_points
    }

    PARTNER_STAFFS {
        int user_id PK,FK
        int partner_id FK
        varchar staff_code
    }

    ADMINS {
        int user_id PK,FK
        enum admin_level "super_admin | moderator"
    }

    SESSIONS {
        int id PK
        int user_id FK
        varchar token_hash UK
        varchar device_info
        datetime expires_at
        tinyint revoked
        datetime created_at
    }

    WASTE_CATEGORIES {
        int id PK
        varchar code UK
        varchar name
        enum official_group "recyclable | food | other"
        tinyint is_hazardous
        text disposal_guide
        varchar icon_url
        datetime updated_at
    }

    SCANS {
        int id PK
        int user_id FK
        int category_id FK
        float confidence
        varchar image_path
        int points_earned
        datetime created_at
        datetime deleted_at
    }

    DAILY_SCAN_LIMITS {
        int user_id PK,FK
        date scan_date PK
        int scan_count
        int points_today
    }

    ITEMS {
        int id PK
        int category_id FK
        varchar name
        varchar keywords
        text note
        datetime updated_at
    }

    COLLECTION_POINTS {
        int id PK
        varchar name
        varchar address
        double latitude
        double longitude
        point location
        time opens_at
        time closes_at
        varchar open_days
        enum status "pending | approved | rejected"
        int suggested_by FK
        int approved_by FK
        datetime created_at
        datetime updated_at
    }

    POINT_CATEGORIES {
        int point_id PK,FK
        int category_id PK,FK
    }

    BADGES {
        int id PK
        varchar code UK
        varchar name
        text description
        varchar icon_url
        enum condition_type
        int condition_value
    }

    USER_BADGES {
        int user_id PK,FK
        int badge_id PK,FK
        datetime earned_at
    }

    PLANTS {
        int id PK
        varchar code UK
        varchar name
        text description
        text care_guide
        varchar image_url
        int points_required
        tinyint is_active
        datetime created_at
        datetime updated_at
    }

    PLANT_ITEMS {
        int id PK
        int plant_id FK
        int partner_id FK
        varchar barcode UK
        enum status "available | redeemed | damaged"
        datetime redeemed_at
        datetime created_at
        datetime updated_at
    }

    REDEMPTIONS {
        int id PK
        int user_id FK
        int plant_id FK
        int partner_id FK
        int plant_item_id FK,UK
        int verified_by FK
        varchar qr_token UK
        int points_spent
        enum status "pending | redeemed | expired | cancelled"
        datetime expires_at
        datetime redeemed_at
        datetime created_at
        datetime updated_at
    }

    REDEMPTION_RECEIPTS {
        int id PK
        varchar receipt_no UK
        int redemption_id FK,UK
        int user_id FK
        int partner_id FK
        int plant_item_id FK
        int issued_by FK
        varchar customer_name
        varchar partner_name
        varchar partner_address
        varchar plant_name
        varchar plant_barcode
        int points_spent
        datetime issued_at
    }

    AUDIT_LOGS {
        bigint id PK
        int admin_id FK
        varchar action
        varchar target_table
        int target_id
        json detail
        varchar ip_address
        datetime created_at
    }
```

---

<a id="3-phan-he"></a>
## 3. Chi Tiết Các Phân Hệ & Đặc Tả Bảng

<a id="31-tai-khoan"></a>
### 3.1. Phân hệ Tài khoản, Kế thừa EER & Phiên đăng nhập (5 bảng)

| Bảng | Vai trò | Cột chính & Ràng buộc |
|---|---|---|
| **`users`** | Thực thể cha lưu thông tin xác thực & hồ sơ dùng chung. | `id` (PK), `username` (UK), `email` (UK), `password_hash` (bcrypt), `full_name`, `avatar_url`, `role` (`'user' \| 'partner' \| 'admin'`), `is_active`, `created_at`, `updated_at`. |
| **`customers`** | Kế thừa `1–1` từ `users` cho người dùng app Android (quét rác, tích điểm, đổi cây). | `user_id` (PK, FK → `users.id` `ON DELETE CASCADE`), `total_points` (`CHECK >= 0`, index `DESC` cho bảng xếp hạng). |
| **`partner_staffs`** | Kế thừa `1–1` từ `users` cho nhân viên bên thứ 3 tại quầy đổi cây. | `user_id` (PK, FK → `users.id`), `partner_id` (FK → `partners.id` `ON DELETE RESTRICT`), `staff_code`. |
| **`admins`** | Kế thừa `1–1` từ `users` cho quản trị viên hệ thống. | `user_id` (PK, FK → `users.id`), `admin_level` (`'super_admin' \| 'moderator'`). |
| **`sessions`** | Quản lý phiên đăng nhập đa thiết bị, hỗ trợ thu hồi JWT khi logout. | `id` (PK), `user_id` (FK → `users.id`), `token_hash` (UK, SHA-256 của JWT), `device_info`, `expires_at`, `revoked`. |

> **Lợi ích thiết kế:** Mọi vai trò đều dùng chung một API `/auth/login`, `/auth/logout` và bảng `sessions`, nhưng các nghiệp vụ nhạy cảm (tích điểm, xác thực QR tại quầy, duyệt điểm thu gom, ghi nhật ký admin) được khóa ngoại ràng buộc đúng bảng con tương ứng.

---

<a id="32-quet-rac"></a>
### 3.2. Phân hệ Quét rác, Tích điểm & Huy hiệu (5 bảng)

| Bảng | Vai trò | Cột chính & Ghi chú |
|---|---|---|
| **`waste_categories`** | Danh mục 8 nhóm rác chuẩn, khớp trực tiếp với nhãn đầu ra của mô hình TFLite. | `id` (PK), `code` (UK – khớp `labels.txt`), `name`, `official_group` (`'recyclable' \| 'food' \| 'other'` theo Luật BVMT 2020), `is_hazardous`, `disposal_guide`, `icon_url`. |
| **`scans`** | Lưu lịch sử các lần quét rác của khách hàng (`customers`). | `id` (PK), `user_id` (FK → `customers.user_id`), `category_id` (FK), `confidence` (`FLOAT`), `image_path` (đường dẫn tương đối `/uploads/...`), `points_earned`, `created_at`, `deleted_at` (xóa mềm). |
| **`daily_scan_limits`** | Theo dõi số lượt quét có thưởng trong ngày theo `O(1)` thay vì `COUNT(*)` trên toàn bộ `scans`. | Khóa chính kép `(user_id, scan_date)`, `scan_count`, `points_today`. Mặc định backend giới hạn tối đa **5 lượt cộng điểm/ngày** (`confidence >= 0.7`, `+10 điểm/lượt`). |
| **`badges`** | Định nghĩa các mốc huy hiệu thành tích. | `id` (PK), `code` (UK), `name`, `description`, `icon_url`, `condition_type` (`'total_scans' \| 'total_points' \| 'streak_days' \| 'category_scans'`), `condition_value`. |
| **`user_badges`** | Lưu các huy hiệu mà khách hàng đã mở khóa. | Khóa chính kép `(user_id, badge_id)`, `earned_at`. |

---

<a id="33-ban-do"></a>
### 3.3. Phân hệ Tra cứu vật phẩm & Bản đồ điểm thu gom (3 bảng)

| Bảng | Vai trò | Cột chính & Ghi chú |
|---|---|---|
| **`items`** | Từ điển tra cứu vật phẩm thường gặp (pin AA, hộp sữa giấy, ly trà sữa...) để gợi ý nhóm rác đúng. | `id` (PK), `category_id` (FK), `name`, `keywords`, `note`. Có `FULLTEXT INDEX ft_items (name, keywords)`. |
| **`collection_points`** | Địa điểm thu gom rác tái chế / rác nguy hại trên bản đồ. | `id` (PK), `name`, `address`, `latitude`, `longitude`, `location` (`POINT SRID 4326`, `SPATIAL INDEX`), `opens_at`, `closes_at`, `open_days`, `status` (`'pending' \| 'approved' \| 'rejected'`), `suggested_by` (FK → `customers.user_id`), `approved_by` (FK → `admins.user_id`). |
| **`point_categories`** | Bảng trung gian `N–N` xác định mỗi điểm thu gom tiếp nhận những loại rác nào. | Khóa chính kép `(point_id, category_id)`. |

---

<a id="34-doi-thuong"></a>
### 3.4. Phân hệ Đổi cây thưởng qua Bên thứ 3 (5 bảng)

Phân hệ này phục vụ tab **"Đổi thưởng"** trên Android App và quy trình đối soát tại quầy của đối tác bên thứ 3:

| Bảng | Vai trò | Cột chính & Ghi chú |
|---|---|---|
| **`partners`** | Thông tin các địa điểm đối tác bên thứ 3 (vườn ươm, cửa hàng cây xanh). | `id` (PK), `code` (UK), `name`, `address`, `phone`, `latitude`, `longitude`, `location` (`POINT SRID 4326`, `SPATIAL INDEX`), `opens_at`, `closes_at`, `open_days`, `is_active`. |
| **`plants`** | Danh mục các loại cây hiển thị trên tab **"Đổi thưởng"** để khách hàng chọn theo số điểm. | `id` (PK), `code` (UK), `name`, `description`, `care_guide`, `image_url`, `points_required` (`CHECK > 0`), `is_active`. |
| **`plant_items`** | Quản lý **từng chậu cây vật lý bằng `barcode` riêng** trong kho của từng đối tác. | `id` (PK), `plant_id` (FK), `partner_id` (FK), `barcode` (UK), `status` (`'available' \| 'redeemed' \| 'damaged'`), `redeemed_at`. |
| **`redemptions`** | Phiếu đổi thưởng sinh **QR code check-in** (dùng 1 lần, hiệu lực **28 ngày**). | `id` (PK), `user_id` (FK → `customers.user_id`), `plant_id` (FK), `partner_id` (FK nullable), `plant_item_id` (FK, UK – khóa `1–1` với cây thực tế đã giao), `verified_by` (FK → `partner_staffs.user_id`), `qr_token` (UK), `points_spent` (`CHECK > 0`), `status` (`'pending' \| 'redeemed' \| 'expired' \| 'cancelled'`), `expires_at` (`created_at + 28 ngày`), `redeemed_at`. |
| **`redemption_receipts`** | **Hóa đơn minh chứng** xuất ra khi đối tác quét thành công cả QR check-in và barcode cây. | `id` (PK), `receipt_no` (UK, dạng `HD-YYYYMMDD-000001`), `redemption_id` (FK, UK), `user_id`, `partner_id`, `plant_item_id`, `issued_by` (FK → `partner_staffs.user_id`), cùng các cột snapshot bất biến: `customer_name`, `partner_name`, `partner_address`, `plant_name`, `plant_barcode`, `points_spent`, `issued_at`. |

---

<a id="35-audit"></a>
### 3.5. Phân hệ Quản trị & Nhật ký kiểm toán (1 bảng)

| Bảng | Vai trò | Cột chính & Ghi chú |
|---|---|---|
| **`audit_logs`** | Lưu lại toàn bộ lịch sử thao tác quản trị của `admins` để truy vết khi cần. | `id` (`BIGINT` PK), `admin_id` (FK → `admins.user_id`), `action` (`APPROVE_POINT`, `CREATE_PLANT`...), `target_table`, `target_id`, `detail` (`JSON`), `ip_address`, `created_at`. |

---

<a id="4-triggers"></a>
## 4. SQL Triggers & Ràng Buộc Toàn Vẹn

| Trigger | Sự kiện | Chức năng |
|---|---|---|
| **`trg_scan_insert`** | `AFTER INSERT ON scans` | Nếu `points_earned > 0` và `deleted_at IS NULL`: tự động cộng `points_earned` vào `customers.total_points` và `INSERT ... ON DUPLICATE KEY UPDATE` vào `daily_scan_limits`. |
| **`trg_scan_soft_delete`** | `BEFORE UPDATE ON scans` | Khi đánh dấu xóa mềm (`OLD.deleted_at IS NULL` → `NEW.deleted_at IS NOT NULL`): tự động trừ `OLD.points_earned` khỏi `customers.total_points` (dùng `GREATEST(0, ...)`). |
| **`trg_redemption_insert`** | `AFTER INSERT ON redemptions` | Trừ ngay `NEW.points_spent` khỏi `customers.total_points` khi khách bấm đổi cây tạo mã QR (chống double-spend). |
| **`trg_redemption_status_update`** | `AFTER UPDATE ON redemptions` | Nếu khách hủy phiếu đổi khi đang `pending` (`OLD.status = 'pending'` → `NEW.status = 'cancelled'`): hoàn lại `OLD.points_spent` vào `customers.total_points`. |

**Các ràng buộc bảo vệ dữ liệu quan trọng:**
- `chk_customer_points`: `CHECK (total_points >= 0)` ngăn tuyệt đối trường hợp điểm bị âm ở tầng DB.
- `uq_redemption_item` trên `redemptions(plant_item_id)`: đảm bảo 1 chậu cây vật lý (1 barcode) không thể bị gán cho 2 phiếu đổi khác nhau.
- `uq_receipt_redemption` trên `redemption_receipts(redemption_id)`: đảm bảo 1 lượt đổi chỉ xuất đúng 1 hóa đơn duy nhất.

---

<a id="5-luong-nghiep-vu"></a>
## 5. Luồng Nghiệp Vụ Trọng Tâm

### Luồng đổi cây qua bên thứ 3 (QR Check-in + Barcode + Hóa đơn)

```mermaid
sequenceDiagram
  autonumber
  actor Customer as Khách Hàng (Android App)
  actor Partner as Nhân Viên Bên Thứ 3
  participant API as Backend API (/rewards & /partner)
  participant DB as MySQL (Triggers & InnoDB Lock)

  Customer->>API: POST /api/v1/rewards/redemptions (plant_id)
  API->>DB: Khóa customers (FOR UPDATE), kiểm tra total_points >= points_required & tồn kho > 0
  API->>DB: INSERT redemptions (qr_token, status='pending', expires_at = NOW() + 28 ngày)
  DB-->>DB: Trigger trg_redemption_insert trừ điểm ngay
  API-->>Customer: Trả về qr_token (hiển thị QR check-in hiệu lực 28 ngày)

  Note over Customer,Partner: Trong vòng 28 ngày, khách mang QR đến địa điểm đối tác
  Partner->>API: GET /api/v1/partner/redemptions/check?qr_token=...
  API-->>Partner: Xác nhận QR hợp lệ & thông tin loại cây khách đã chọn

  Partner->>API: POST /api/v1/partner/redemptions/verify (qr_token, barcode)
  API->>DB: Transaction FOR UPDATE trên redemptions & plant_items
  API->>DB: Kiểm tra khớp loại cây, thuộc kho đối tác, status='available', chưa quá 28 ngày
  API->>DB: Cập nhật plant_items='redeemed', redemptions='redeemed' (QR hết hiệu lực)
  API->>DB: INSERT redemption_receipts (HD-YYYYMMDD-XXXXXX)
  API-->>Partner: Trả JSON hóa đơn đầy đủ để in minh chứng
```

---

<a id="6-seed-data"></a>
## 6. Dữ Liệu Mẫu Mặc Định (`seed.sql`)

File [seed.sql](seed.sql) nạp sẵn bộ dữ liệu tối thiểu để chạy và kiểm thử ngay:

| Nhóm dữ liệu | Nội dung đã seed |
|---|---|
| **Nhóm rác (`waste_categories`)** | `8` nhóm chuẩn khớp nhãn TFLite: `plastic`, `paper`, `metal`, `glass`, `organic`, `battery` (nguy hại), `electronics` (nguy hại), `general`. |
| **Huy hiệu (`badges`)** | `7` huy hiệu: *Mầm Xanh*, *Người Phân Loại*, *Chiến Binh Xanh*, *Đại Sứ Xanh*, *Điểm Xanh 100*, *Điểm Xanh 500*, *Người Hùng Pin*. |
| **Đối tác bên thứ 3 (`partners`)** | `2` điểm đổi cây tại TP.HCM: `ECO_GARDEN_Q1` (Quận 1) và `GREEN_NURSERY_TD` (TP. Thủ Đức). |
| **Loại cây (`plants`)** | `4` loại cây: *Sen đá nâu mini* (`50` điểm), *Xương rồng tai thỏ* (`80` điểm), *Cây trầu bà thủy sinh* (`120` điểm), *Cây lưỡi hổ mini* (`150` điểm). |
| **Kho cây barcode (`plant_items`)** | `8` chậu cây gắn barcode riêng (`ECO-SD-Q1-0001`, `ECO-XR-Q1-0001`, `ECO-SD-TD-0001`...) ở trạng thái `available`. |
| **Tài khoản mẫu (`users` + con)** | `admin` (bảng `admins`, `super_admin`) và `partner_q1` (bảng `partner_staffs`, mã `NV-Q1-01`). |

> [!WARNING]
> Hai tài khoản `admin` và `partner_q1` trong `seed.sql` đang dùng `password_hash` dạng placeholder (`$2b$10$placeholder_replace_before_deploy_...`). Hãy cập nhật hash `bcrypt` thật trước khi đăng nhập bằng các tài khoản này hoặc dùng môi trường production.

---

<a id="7-huong-dan"></a>
## 7. Hướng Dẫn Khởi Tạo & Bảo Trì

### Tạo mới cơ sở dữ liệu

Từ thư mục gốc của dự án (`ecosnap/`):

```bash
mysql -u root -p < database/schema.sql
mysql -u root -p < database/seed.sql
```

### Reset lại hoàn toàn khi có thay đổi schema

```sql
DROP DATABASE IF EXISTS ecosnap;
```

Sau đó chạy lại `schema.sql` và `seed.sql` như trên.

### Lưu ý kỹ thuật khi vận hành MySQL 8.0+

1. **Spatial Coordinates (`SRID 4326`):** Khi thêm thủ công dữ liệu có cột `location` vào `partners` hoặc `collection_points`, luôn truyền `'axis-order=long-lat'` để tránh lỗi lệch trục kinh độ/vĩ độ của chuẩn EPSG:4326:
   ```sql
   ST_GeomFromText('POINT(106.7009 10.7769)', 4326, 'axis-order=long-lat')
   ```
2. **Tìm kiếm từ khóa ngắn (`FULLTEXT`):** Mặc định MySQL InnoDB bỏ qua từ khóa dưới `3` ký tự khi dùng `MATCH(...) AGAINST(...)`. Nếu muốn hỗ trợ từ 1–2 ký tự ở mức DB, thêm vào `my.ini` / `my.cnf` và chạy `OPTIMIZE TABLE items;`, hoặc xử lý fallback sang `LIKE` trong tầng service Node.js đối với chuỗi tìm kiếm ngắn.
