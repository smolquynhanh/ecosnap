# EcoSnap Android App (Kotlin)

Ứng dụng Android của **EcoSnap**: nhận diện rác bằng **MobileNetV3 + MediaPipe** ngay trên thiết bị, tích điểm xanh, đổi cây tại điểm đối tác. Một APK phục vụ ba vai trò (`user`, `partner`, `admin`); sau khi đăng nhập, `RoleRouter` mở đúng khu làm việc theo `role` của tài khoản. Tổng quan dự án: [`../README.md`](../README.md).

- `applicationId`: `com.mobile.ecosnap` · `minSdk 24` · `targetSdk`/`compileSdk 37` · Java 17 · AGP `9.3.3`
- UI dùng **View + ViewBinding** (không dùng Compose), điều hướng bằng `BottomNavigationView` + Fragment.

## Khu làm việc theo vai trò

| Vai trò | Activity chính | Thanh điều hướng | Màn hình đáng chú ý |
| :--- | :--- | :--- | :--- |
| **Người dùng** | `UserMainActivity` | Trang chủ · Lịch sử · Đổi cây · Bản đồ · Cá nhân | `ScanActivity` (CameraX/thư viện ảnh), `ScanResultActivity` (xác nhận/đổi nhãn), `LookupActivity`, `PlantDetailActivity`, `QrActivity`, `MyCodesActivity`, `PointHistoryActivity`, `SuggestPointActivity`, `EditProfileActivity`, `ChangePasswordActivity` |
| **Đối tác – Staff** | `PartnerMainActivity` | Quét mã · Kho cây · Lịch sử đổi | `ScannerActivity` (quét QR rồi `barcode` chậu cây), `RedeemResultActivity` |
| **Đối tác – Manager** | `PartnerMainActivity` | Thống kê · Kho cây · Lịch sử đổi · Nhân sự · Quét mã | `PlantEditActivity`, in nhãn `barcode` ra PDF (`PlantLabelPdfGenerator`) |
| **Quản trị** | `AdminMainActivity` | Tổng quan · Tài khoản · Điểm gom · Danh mục · Email | `AdminFeedbackActivity` (duyệt báo sai, đánh dấu đã train) |
| **Chung** | `SplashActivity` → `WelcomeActivity` | — | `LoginActivity`, `RegisterActivity`, `ConfirmEmailActivity` (OTP), `ForgotPasswordActivity` |

## Cấu trúc mã nguồn

```text
app/src/main/java/com/mobile/ecosnap/
├── EcoSnapApp.kt            # Application + AppContainer (gson, SessionManager, NetworkClient, EcoSnapRepository)
├── core/
│   ├── ai/                  # OnDeviceWasteClassifier (MediaPipe ImageClassifier), WasteCatalog (nhãn, mã -> hiển thị)
│   ├── config/              # AppConfig: base URL, timeout
│   ├── data/                # EcoSnapApiService (Retrofit), EcoSnapRepository
│   ├── model/               # DTO dùng chung
│   ├── network/             # NetworkClient: OkHttp, gắn Bearer JWT, báo hết phiên khi server trả 401
│   ├── session/             # SessionManager (SharedPreferences: token, người dùng)
│   ├── theme/               # Chủ đề Noel theo mùa (SeasonalThemeManager, SnowfallView)
│   ├── ui/                  # Base*Activity/Fragment, RoleRouter, adapter, biểu đồ, helper trạng thái
│   └── util/                # Ảnh, QR, PDF hợp đồng/nhãn, geocoder, thông báo, validator
└── ui/{auth,user,partner,admin}/
app/src/main/assets/         # waste_classifier.tflite, labels.txt
app/src/test/                # Unit test + Robolectric
```

## Nhận diện trên thiết bị

- Model `assets/waste_classifier.tflite` (MobileNetV3, đã gắn TFLite Metadata) và `assets/labels.txt` với **10 nhãn**: `plastic, paper, metal, glass, organic, battery, electronics, general, textile, not_waste`. Thứ tự phải khớp model; xem [`../ml/README.md`](../ml/README.md).
- Khi mở màn hình chính của người dùng trên mạng không tính phí dữ liệu, app kiểm tra `GET /models/latest`. Nếu có bản cập nhật, app tải qua HTTPS cùng máy chủ, kiểm tra SHA-256, thứ tự 10 nhãn và chạy thử MediaPipe trước khi chuyển phiên bản. Khi tải thất bại, app giữ model hiện tại. APK vẫn có sẵn model để quét ngoại tuyến.
- Ảnh được cắt vuông ở giữa (khớp khung ngắm) trước khi đưa vào model; ảnh lưu và gửi server vẫn là toàn khung.
- Ngưỡng: `LOW_CONFIDENCE_THRESHOLD = 0.55` (thấp hơn thì báo "Không nhận ra rác", người dùng vẫn tự chọn loại để lưu lịch sử nhưng không cộng điểm), `MIN_REWARD_CONFIDENCE = 0.85` (đủ điều kiện cộng điểm, khớp `app.scan.min-confidence` của backend).
- `textile` chỉ hướng dẫn xử lý, `not_waste` báo "Đây không phải là rác": cả hai không gửi lên server và không cộng điểm. Với 8 nhóm rác, người dùng xác nhận hoặc đổi nhãn rồi mới `POST /scans`.
- Tệp `.tflite` được khai báo `noCompress` trong `build.gradle.kts` nên không bị nén trong APK.

## Cấu hình địa chỉ server

Base URL được sinh vào `BuildConfig.DEFAULT_BASE_URL` lúc build, từ property Gradle `ECOSNAP_BASE_URL`: mặc định lấy trong `android-app/gradle.properties` (server production `https://ecosnap-project.duckdns.org`), ghi đè bằng `-PECOSNAP_BASE_URL=…`. Nếu property không tồn tại thì mới đọc biến môi trường `ECOSNAP_BASE_URL`, rồi cuối cùng dùng `http://10.0.2.2:3000`. Chuỗi được chuẩn hóa về dạng `…/api/v1/`. App **không** còn màn hình đổi server; muốn trỏ về backend khác phải build lại.

```bash
# Backend local từ Emulator
./gradlew assembleDebug -PECOSNAP_BASE_URL=http://10.0.2.2:3000
# Backend local từ thiết bị thật cắm USB (task setupAdbReverse tự chạy `adb reverse tcp:3000 tcp:3000`)
./gradlew assembleDebug -PECOSNAP_BASE_URL=http://127.0.0.1:3000
```

`network_security_config.xml` đang cho phép HTTP (cleartext) để chạy thử với backend local. Timeout kết nối 30 giây, đọc/ghi 65 giây vì DB Neon có thể cần thời gian thức dậy.

> Các nút đăng nhập nhanh tài khoản demo chỉ hiện ở bản debug; bản release ẩn chúng.

## Quyền & thư viện chính

Quyền: `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA`, `ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION` (bản đồ, điểm gần nhất), `POST_NOTIFICATIONS`.

| Mục đích | Thư viện |
| :--- | :--- |
| Mạng | Retrofit `2.11.0`, OkHttp `4.12.0` (+ logging), Gson |
| Camera & AI | CameraX `1.4.1`, MediaPipe Tasks Vision `0.10.29` |
| Bản đồ & vị trí | osmdroid `6.1.18`, Google Play Services Location |
| QR / barcode | ZXing core + `zxing-android-embedded` |
| Ảnh & biểu đồ | Glide `4.16.0`, MPAndroidChart `v3.1.0` |
| UI | Material `1.12.0`, AndroidX (RecyclerView, SwipeRefresh, ConstraintLayout…), Coroutines |

## Kiểm thử

```bash
./gradlew testDebugUnitTest          # Windows: .\gradlew.bat testDebugUnitTest
./gradlew connectedDebugAndroidTest  # cần thiết bị/emulator
```

Unit test gồm `WasteClassifierUnitTest`, `CoreAndAuthUnitTest`, `SeasonalThemeUnitTest`, `SeasonalThemeRenderTest` và `screens/UiTourTest` (Robolectric dựng các màn hình bằng tài nguyên thật).

## Ghi công

Ảnh cây: [`PHOTO_CREDITS.md`](PHOTO_CREDITS.md). Bản đồ: © đóng góp viên [OpenStreetMap](https://www.openstreetmap.org/copyright), hiển thị qua `CopyrightOverlay` của osmdroid.
