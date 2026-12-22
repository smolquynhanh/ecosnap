# Hình dùng chung

Bản gốc của logo, icon và hình nền cho **app Android** và **website quản trị**. Chỉ sửa ở đây, rồi chạy từ gốc repo:

```bash
python assets/sync.py           # cập nhật app và website
python assets/sync.py --check   # chỉ kiểm tra có bản sao nào bị lệch không
```

Cần commit cả thư mục này lẫn các file được cập nhật.

## Cấu trúc

| Thư mục | Nội dung |
| :--- | :--- |
| `common/` | Giống nhau ở mọi theme: chữ EcoSnap (`wordmark`) |
| `default/` | Theme Mặc định |
| `christmas/` | Theme Giáng sinh, thêm `scene/` là cây thông, đồi, rừng thông (theme Mặc định không có) |

Hai theme dùng **cùng tên file**, nên đổi theme chỉ là đổi thư mục:

| File | Dùng khi | App | Website |
| :--- | :--- | :---: | :---: |
| `logo.svg` | Nền sáng | ✓ | ✓ |
| `logo-on-dark.svg` | Nền tối hoặc nền màu | Mặc định | ✓ |
| `app-icon.svg` | Icon trên tab trình duyệt | | ✓ |
| `icons/<tên>.svg` | Thanh điều hướng dưới. Theme Giáng sinh có thêm `<tên>-active.svg` cho mục đang chọn | ✓ | |

## Thêm hoặc sửa hình

- Hình cho app chỉ được dùng thẻ `<path>` với `fill`, `stroke`, `stroke-width`, `stroke-linecap`, `stroke-linejoin`; script sẽ báo lỗi nếu gặp thứ khác. Hình chỉ dùng cho website thì không giới hạn.
- `fill="currentColor"` dành cho icon một màu để app tự nhuộm theo theme.
- Hình mới cần khai báo trong `ANDROID` hoặc `WEB_FILES` ở đầu [`sync.py`](sync.py).
- Icon ngoài màn hình chính điện thoại (`ic_launcher_*`, `mipmap-*`) có định dạng riêng của Android nên vẫn sửa trực tiếp trong app; nếu đổi thì sửa cả `app-icon.svg`.
- Ảnh chụp các loại cây nằm trong app, nguồn và giấy phép ở [PHOTO_CREDITS.md](../android-app/PHOTO_CREDITS.md).
