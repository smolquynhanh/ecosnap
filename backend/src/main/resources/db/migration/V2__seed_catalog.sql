-- =====================================================================
--  ECOSNAP – FLYWAY V2: DANH MỤC THAM CHIẾU LÕI (AN TOÀN CHO PRODUCTION)
--  Chỉ chứa danh mục tĩnh (8 nhóm rác, huy hiệu, từ điển vật phẩm, model v1).
--  KHÔNG chứa tài khoản hay dữ liệu demo (dùng profile `dev` với `DEMO_BOOTSTRAP=true`).
-- =====================================================================

-- 1. 8 nhóm rác chuẩn (khớp thứ tự nhãn TFLite MobileNetV3)
INSERT INTO waste_categories (code, name, official_group, is_hazardous, reward_points, color_hex, disposal_guide) VALUES
('plastic',     'Nhựa tái chế',       'recyclable', FALSE, 10, '#1E88E5', E'1. Đổ sạch nước, tráng sơ chai/hộp.\n2. Bóp dẹp để tiết kiệm chỗ.\n3. Bỏ vào thùng tái chế hoặc mang đến điểm thu gom nhựa.'),
('paper',       'Giấy / Carton',      'recyclable', FALSE,  8, '#8D6E63', E'1. Giữ giấy khô, không dính dầu mỡ.\n2. Gấp phẳng thùng carton, gỡ băng keo.\n3. Hộp sữa giấy: tráng sạch, ép dẹp.'),
('metal',       'Kim loại',           'recyclable', FALSE, 12, '#607D8B', E'1. Tráng sạch lon, hộp kim loại.\n2. Bóp dẹp lon nhôm.\n3. Mang đến điểm thu mua phế liệu/tái chế.'),
('glass',       'Thủy tinh',          'recyclable', FALSE, 10, '#00897B', E'1. Tháo nắp, tráng sạch chai lọ.\n2. Không bỏ chung kính vỡ, gương, bóng đèn.\n3. Đặt nhẹ vào thùng thủy tinh.'),
('organic',     'Rác hữu cơ',         'food',       FALSE,  5, '#43A047', E'1. Tách riêng thức ăn thừa, vỏ trái cây.\n2. Để ráo nước, không lẫn túi nilon.\n3. Có thể ủ compost để bón cây.'),
('battery',     'Rác nguy hại / Pin', 'other',      TRUE,  20, '#E53935', E'1. KHÔNG bỏ chung rác sinh hoạt.\n2. Dán băng keo hai cực pin, cho vào hộp kín.\n3. Mang đến điểm thu gom pin/rác nguy hại.'),
('electronics', 'Rác điện tử',        'other',      TRUE,  15, '#FB8C00', E'1. KHÔNG tháo rời pin phồng.\n2. Xóa dữ liệu cá nhân nếu có.\n3. Mang đến trung tâm bảo hành hoặc điểm thu gom e-waste.'),
('general',     'Rác sinh hoạt khác', 'other',      FALSE,  5, '#757575', E'1. Buộc gọn trong túi rác sinh hoạt.\n2. Tách riêng các phần có thể tái chế trước khi bỏ.')
ON CONFLICT (code) DO UPDATE SET
  name           = EXCLUDED.name,
  official_group = EXCLUDED.official_group,
  is_hazardous   = EXCLUDED.is_hazardous,
  reward_points  = EXCLUDED.reward_points,
  color_hex      = EXCLUDED.color_hex,
  disposal_guide = EXCLUDED.disposal_guide;

-- 2. Phiên bản model AI mặc định đóng gói trong APK
INSERT INTO model_versions (version, architecture, runtime, notes, is_active) VALUES
('mobilenetv3_v1.0.0', 'MobileNetV3', 'MediaPipe', 'Phiên bản model khởi tạo đóng gói trong APK.', TRUE)
ON CONFLICT (version) DO NOTHING;

-- 3. Danh mục huy hiệu thành tích xanh
INSERT INTO badges (code, name, description, condition_type, condition_value) VALUES
('first_scan',  'Mầm Xanh',        'Thực hiện lần quét đầu tiên', 'total_scans',  1),
('scan_10',     'Người Phân Loại', 'Thực hiện 10 lần quét',       'total_scans',  10),
('scan_50',     'Chiến Binh Xanh', 'Thực hiện 50 lần quét',       'total_scans',  50),
('scan_200',    'Đại Sứ Xanh',     'Thực hiện 200 lần quét',      'total_scans',  200),
('points_100',  'Điểm Xanh 100',   'Tích lũy 100 điểm xanh',      'total_points', 100),
('points_500',  'Điểm Xanh 500',   'Tích lũy 500 điểm xanh',      'total_points', 500)
ON CONFLICT (code) DO UPDATE SET
  name        = EXCLUDED.name,
  description = EXCLUDED.description;

INSERT INTO badges (code, name, description, condition_type, condition_category_id, condition_value)
SELECT 'hazardous_hero', 'Người Hùng Pin', 'Phân loại đúng 5 lần rác nguy hại', 'category_scans', id, 5
FROM waste_categories WHERE code = 'battery'
ON CONFLICT (code) DO UPDATE SET
  name        = EXCLUDED.name,
  description = EXCLUDED.description;

-- 4. Từ điển vật phẩm tra cứu nhanh
INSERT INTO items (category_id, name, keywords, note)
SELECT wc.id, v.item_name, v.keywords, v.note
FROM (VALUES
  ('plastic',     'Chai nhựa PET nước suối / nước ngọt',
                  'chai suối chai trà xanh pet nhựa trong',
                  'Đổ hết nước thừa, tháo nhãn màng co nếu dễ bóc, bóp dẹp chai trước khi bỏ thùng tái chế.'),
  ('plastic',     'Bình nhựa HDPE đựng sữa tắm / nước giặt',
                  'can nhựa bình xà phòng dầu gội hdpe',
                  'Tráng sạch bọt xà phòng và để ráo trước khi phân loại.'),
  ('paper',       'Thùng giấy carton đóng hàng',
                  'hộp giấy shopee lazada bìa cứng carton',
                  'Gỡ bỏ băng keo nhựa và xốp chống sốc, gấp phẳng để tiết kiệm diện tích.'),
  ('paper',       'Vỏ hộp sữa giấy (Tetra Pak)',
                  'hộp sữa tươi hộp nước trái cây giấy tráng nhôm',
                  'Cắt góc, tráng sạch sữa thừa bên trong, làm phẳng và đem tới điểm thu gom vỏ hộp sữa.'),
  ('metal',       'Lon nhôm nước giải khát / lon bia',
                  'vỏ lon coca pepsi bia nhôm',
                  'Tráng sơ nước đường còn sót để tránh kiến, ép dẹp theo chiều dọc.'),
  ('metal',       'Hộp thiếc thực phẩm đóng hộp',
                  'đồ hộp cá hộp sữa đặc lon sắt thiếc',
                  'Rửa sạch dầu mỡ và cẩn thận phần nắp sắc cạnh.'),
  ('glass',       'Chai lọ thủy tinh đựng gia vị / nước mắm',
                  'chai tương ớt lọ mứt hũ thủy tinh',
                  'Tháo nắp nhựa/kim loại phân loại riêng, tráng sạch phần cặn bên trong.'),
  ('glass',       'Mảnh ly cốc thủy tinh vỡ',
                  'kính vỡ chén sành mảnh thủy tinh',
                  'Gói nhiều lớp bằng giấy báo dày, ghi rõ "Thủy tinh vỡ" bên ngoài để bảo vệ công nhân thu gom.'),
  ('organic',     'Vỏ trái cây và rau củ thừa',
                  'vỏ chuối vỏ cam rau héo cơm thừa bã cà phê',
                  'Để ráo nước, rất thích hợp ủ phân hữu cơ (compost) trồng cây tại nhà.'),
  ('organic',     'Bã trà và bã cà phê',
                  'xác cà phê túi lọc trà hữu cơ',
                  'Tách bỏ ghim bấm kim loại trên túi lọc trà trước khi ủ phân bón cho cây.'),
  ('battery',     'Pin tiểu AA / AAA / pin cúc áo đã hết',
                  'pin đồng hồ pin điều khiển remote pin kiềm',
                  'Dán băng keo che hai đầu cực pin, gom vào lọ nhựa khô và đem tới trạm thu gom pin.'),
  ('battery',     'Pin sạc dự phòng phồng / hỏng (Lithium-ion)',
                  'sạc dự phòng pin điện thoại phồng cháy nổ',
                  'TUYỆT ĐỐI không nén ép hoặc vứt thùng rác thường vì nguy cơ cháy nổ trên xe ép rác.'),
  ('electronics', 'Điện thoại cũ, tai nghe, cáp sạc hỏng',
                  'dây sạc củ sạc chuột bàn phím hỏng linh kiện',
                  'Xóa dữ liệu cá nhân (nếu còn lên nguồn) và chuyển tới điểm thu hồi rác điện tử.'),
  ('electronics', 'Bóng đèn huỳnh quang / đèn compact hỏng',
                  'bóng đèn tuýp đèn chữ u thủy ngân',
                  'Chứa hơi thủy ngân nguy hại – bọc kỹ tránh vỡ và giao riêng tại điểm thu gom rác nguy hại.'),
  ('general',     'Hộp xốp đựng cơm / ly nhựa dùng một lần bẩn dầu mỡ',
                  'hộp cơm xốp túi nilon bẩn giấy ăn đã dùng',
                  'Nhựa xốp PS bám dầu mỡ thực phẩm không tái chế được – bỏ vào thùng rác sinh hoạt khác.'),
  ('general',     'Khẩu trang y tế và khăn giấy đã qua sử dụng',
                  'khẩu trang bông tẩy trang tăm bông tã giấy',
                  'Buộc kín trong túi rác sinh hoạt thông thường để đảm bảo vệ sinh.')
) AS v(cat_code, item_name, keywords, note)
JOIN waste_categories wc ON wc.code = v.cat_code
ON CONFLICT (name) DO UPDATE SET
  category_id = EXCLUDED.category_id,
  keywords    = EXCLUDED.keywords,
  note        = EXCLUDED.note;
