# EcoSnap Backend (Node.js + Express + MySQL)

REST API cho ứng dụng EcoSnap. Đã có sẵn: đăng ký, đăng nhập, lưu lần quét (upload ảnh + cộng điểm).

## Cấu trúc

```
backend/
├── src/
│   ├── server.js            # Khởi động server
│   ├── app.js               # Cấu hình Express, gắn routes + xử lý lỗi
│   ├── config/              # env.js (cấu hình + quy tắc điểm), db.js (pool MySQL)
│   ├── routes/              # Khai báo đường dẫn → controller
│   ├── controllers/         # Kiểm tra dữ liệu vào, gọi service, trả response
│   ├── services/            # Nghiệp vụ + truy vấn DB (auth, scan, storage ảnh)
│   ├── middleware/          # auth (JWT), upload (multer), errorHandler
│   └── utils/               # HttpError, asyncHandler
├── uploads/                 # Ảnh upload (không commit)
├── .env.example
└── package.json
```

Luồng: `routes → controllers → services → database`. Thêm endpoint mới theo đúng mẫu này.

## Chạy thử

1. Cài **Node.js 18+** và **MySQL**.
2. Tạo database và dữ liệu mẫu (từ thư mục gốc repo):
   ```bash
   mysql -u root -p < database/schema.sql
   mysql -u root -p < database/seed.sql
   ```
3. Cấu hình và chạy:
   ```bash
   cd backend
   cp .env.example .env      # rồi sửa DB_PASSWORD, JWT_SECRET, PUBLIC_BASE_URL
   npm install
   npm run dev
   ```
4. Kiểm tra: mở `http://localhost:3000/api/v1/health` → `{"status":"ok"}`.

## Thử bằng curl (hoặc Postman)

```bash
# Đăng ký
curl -X POST http://localhost:3000/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"minh123","email":"minh@example.com","password":"matkhau123","full_name":"Nguyễn Văn Minh"}'

# Đăng nhập → lấy token
curl -X POST http://localhost:3000/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"minh123","password":"matkhau123"}'

# Lưu một lần quét (thay <TOKEN> và đường dẫn ảnh)
curl -X POST http://localhost:3000/api/v1/scans \
  -H "Authorization: Bearer <TOKEN>" \
  -F "image=@./chai_nhua.jpg" \
  -F "category_code=plastic" \
  -F "confidence=0.92"
```

## Kết nối từ app Android

| Môi trường | Base URL trong Retrofit |
|---|---|
| Emulator | `http://10.0.2.2:3000/api/v1/` |
| Điện thoại thật (cùng Wi-Fi/hotspot) | `http://<IP-máy-tính>:3000/api/v1/` |
| ngrok (HTTPS) | `https://<tên>.ngrok-free.app/api/v1/` |

- Android 9+ chặn HTTP thường: dùng ngrok (HTTPS) hoặc khai báo *network security config* cho IP LAN khi dev.
- Đặt `PUBLIC_BASE_URL` trong `.env` đúng địa chỉ điện thoại truy cập được, để `image_url` trả về mở được ảnh. Đổi ngrok chỉ cần sửa biến này, dữ liệu cũ không hỏng vì DB chỉ lưu đường dẫn tương đối (`image_path`).
- Trong Retrofit, upload ảnh dùng `@Multipart` với `MultipartBody.Part` tên `image` và hai `@Part` text `category_code`, `confidence`.

## Quy tắc điểm (chỉnh trong `src/config/env.js`)

| Tham số | Mặc định |
|---|---|
| Ngưỡng độ tin cậy để được cộng điểm | `0.7` |
| Điểm mỗi lần quét hợp lệ | `10` |
| Số lần quét được cộng điểm mỗi ngày | `5` |
| Dung lượng ảnh tối đa | `5 MB` |

Quét vượt mức hoặc độ tin cậy thấp vẫn được lưu vào lịch sử nhưng `points_earned = 0`. Khi vượt giới hạn ngày, response có `daily_limit_reached: true`.

## Việc tiếp theo (theo `docs/api.md`)

- P0: `GET /users/me`, `PUT /users/me`, `GET /categories`, `GET /scans`
- P1: `GET /scans/:id`, `DELETE /scans/:id`, `GET /items`, `GET /collection-points`, `GET /leaderboard`
- P2: `GET /scans/stats`, `POST /collection-points`
