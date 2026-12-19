# Nguồn dữ liệu huấn luyện EcoSnap (8 nhóm rác + textile + not_waste)

Ghi lại nguồn và giấy phép của MỌI bộ dữ liệu đã dùng. Giấy phép dưới đây đọc từ trang nguồn ngày 2026-12-19;
đọc lại trước khi dùng thương mại. `colab_train_full.ipynb` tải tất cả các bộ "Đang dùng".

| Nguồn | Số ảnh gốc | Lớp | Giấy phép | Trạng thái | Ghi chú |
|---|---|---|---|---|---|
| Kaggle `mostafaabla/garbage-classification` | 15.515 | plastic, paper, metal, glass, organic, battery, general, textile | Database: ODbL, ảnh: © tác giả gốc | Đang dùng | Nền sạch; 7.302 ảnh là quần áo/giày |
| Kaggle `sumn2u/garbage-classification-v2` | 12.259 | như trên | MIT | Đang dùng | Tải về có 3 bản sao cùng bộ ảnh, chỉ dùng `standardized_384` |
| Kaggle `akshat103/e-waste-image-dataset` | 3.000 | electronics, battery | Apache 2.0 | Đang dùng | |
| Kaggle `joebeachcapital/realwaste` (RealWaste, UCI) | 4.752 | plastic, paper, metal, glass, organic, general, textile | CC BY 4.0 (cần ghi nguồn) | Đang dùng | Ảnh thật ở bãi rác |
| TrashNet, Kaggle `feyzazkefe/trashnet` | 2.527 | plastic, paper, metal, glass, general | Kaggle ghi Unknown; repo gốc `garythung/trashnet`: MIT, đề nghị trích dẫn | Đang dùng | Gần như nằm trọn trong bộ 12 lớp, đóng góp rất ít ảnh mới |
| TACO, Kaggle `kneroma/tacotrashdataset` | 1.500 ảnh, 4.784 bbox | plastic, metal, glass, paper, general, organic, battery, textile | CC BY 4.0 (cần ghi nguồn); Kaggle ghi Other | Đang dùng | `taco_to_folders.py` cắt bbox |
| TrashBox, GitHub `nikhilvenkatkumsetty/TrashBox` và `TrashBox-testandvalid` | khoảng 17.800 | plastic, paper, metal, glass, electronics, battery, general | **Repo không có giấy phép**, chỉ đề nghị trích dẫn bài báo IEEE | Đang dùng cho đồ án | Xin phép tác giả hoặc bỏ ra trước khi dùng thương mại |
| `not_waste.zip` | tự gom | not_waste | Của dự án | Đang dùng | Cần vài nghìn ảnh đa dạng để cân với lớp khác |
| Roboflow Universe | | battery, electronics, organic, general | Tùy từng bộ | Chưa dùng | Cần API key, phải chọn và kiểm tra từng bộ |
| Ảnh tự chụp ở Việt Nam | | cả 8 lớp | Của dự án | Nên làm | 150–300 ảnh/lớp, nhiều nền, thiếu sáng |
| Ảnh feedback từ người dùng | | cả 8 lớp | Cần sự đồng ý của người dùng | Đang thu | Có thể chứa mặt/thông tin cá nhân |

## Quy ước nhãn khi các bộ không thống nhất
- Thuốc lá, khẩu trang, găng tay y tế → `general`. Thuốc, ống tiêm → `battery` (trong DB lớp này là "Rác nguy hại / Pin").
- Hộp sữa giấy (tetra pak), cốc giấy → `paper`. Rau củ, lá cây → `organic`.
- Quần áo, giày, vải vụn → `textile`, giới hạn 3.000/1.500 ảnh bằng `--folder-cap` để cân với lớp khác.

## Nguyên tắc khi gộp
- Chia train/val/test 80/10/10. Không dùng điểm test để chỉnh tham số hay chọn model. Xem riêng `by_source` của TACO, RealWaste vì chúng giống ảnh người dùng chụp nhất.
- `prepare_dataset.py` loại ảnh trùng và giữ các ảnh gần trùng cùng một tập train/val/test, vì các bộ công khai chép ảnh của nhau.
- Cân bằng ảnh "studio" và ảnh "ngoài đời", đừng để Kaggle áp đảo.
- `general` (không gồm quần áo): bổ sung giấy ăn, bao bì bẩn, xốp, ống hút, tã.
- `battery`, `electronics`: bổ sung ảnh tự chụp pin AA/AAA, pin điện thoại, sạc, dây cáp.
- `textile` (nhãn thứ 9) và `not_waste` (nhãn thứ 10) chỉ có trong model, không có trong DB. `not_waste` đặt CUỐI danh sách; không đặt tên `other` vì `other` đang là bí danh của `general`.
- `not_waste`: người đang mặc quần áo (để không bị nhận thành `textile`), thú cưng, bàn ghế, phòng, xe, cây cối... đa dạng, số lượng tương đương các lớp khác. Không đưa ảnh có rác vào (tay cầm chai nhựa vẫn là `plastic`).
