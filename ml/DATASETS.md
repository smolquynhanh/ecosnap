# Nguồn dữ liệu huấn luyện EcoSnap (8 nhóm rác + not_waste)

Ghi lại nguồn và giấy phép của MỌI bộ dữ liệu đã dùng. Cập nhật cột "Trạng thái" khi đã xác nhận trên trang gốc.
Các slug/link dưới đây chưa được kiểm tra lại: hãy mở trang gốc và đọc giấy phép trước khi dùng thương mại.

| Nguồn | Lớp liên quan | Giấy phép | Trạng thái | Ghi chú |
|---|---|---|---|---|
| Kaggle `mostafaabla/garbage-classification` | plastic, paper, metal, glass, organic, battery, general | _chưa xác nhận_ | Đang dùng | Nền sạch, nhiều ảnh gần trùng |
| Kaggle `akshat103/e-waste-image-dataset` | electronics, battery | Apache 2.0 (theo trang Kaggle, cần xác nhận lại) | Đã đặt `EWASTE_SLUG` | Có Battery, Player, Microwave, Mobile, Mouse, PCB, Printer, TV, Washing Machine, Keyboard |
| TrashNet | plastic, paper, metal, glass | _chưa xác nhận_ | Tùy chọn | ~2.5k ảnh, nền trắng, chỉ bổ sung |
| TrashBox (GitHub) | plastic, paper, metal, glass, electronics | _chưa xác nhận_ | Tùy chọn | ~17k ảnh |
| TACO | plastic, metal, glass, paper, general | CC BY 4.0 (cần ghi nguồn) | Dùng `taco_to_folders.py` | Định dạng COCO, script cắt bbox ra thư mục theo lớp |
| Roboflow Universe | battery, electronics, organic, general | Tùy từng bộ | Chưa dùng | Kiểm tra giấy phép và chất lượng nhãn từng bộ |
| Ảnh tự chụp ở Việt Nam | cả 8 lớp | Của dự án | Nên làm | 150–300 ảnh/lớp, nhiều nền, thiếu sáng |
| Ảnh feedback từ người dùng | cả 8 lớp | Cần sự đồng ý của người dùng | Đang thu | Có thể chứa mặt/thông tin cá nhân |

## Nguyên tắc khi gộp
- Tách val từ ảnh thật (tự chụp, TACO) trước, không để lẫn với train.
- Dedup bằng perceptual hash (ví dụ `imagehash`), không chỉ SHA-256.
- Cân bằng ảnh "studio" và ảnh "ngoài đời", đừng để Kaggle áp đảo.
- `general` không chỉ clothes/shoes: bổ sung giấy ăn, bao bì bẩn, xốp, ống hút, tã.
- `battery`, `electronics`: bổ sung ảnh tự chụp pin AA/AAA, pin điện thoại, sạc, dây cáp.
- Lớp thứ 9 `not_waste` (không phải rác) đặt CUỐI danh sách; không đặt tên `other` vì `other` đang là bí danh của `general`.
- `not_waste`: người, thú cưng, bàn ghế, phòng, xe, cây cối... đa dạng, số lượng tương đương các lớp khác. Không đưa ảnh có rác vào (tay cầm chai nhựa vẫn là `plastic`).
