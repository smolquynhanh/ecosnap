-- =====================================================================
--  ECOSNAP – DỮ LIỆU KHỞI TẠO MẪU (PostgreSQL SEED v4.0 – Idempotent)
--  Chạy : psql -U postgres -d ecosnap -f database/seed.sql
--  An toàn khi chạy lặp nhiều lần (ON CONFLICT DO UPDATE / DO NOTHING).
-- =====================================================================

-- =====================================================================
-- 1. 8 NHÓM RÁC CHUẨN (khớp thứ tự nhãn TFLite MobileNetV3)
-- =====================================================================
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

-- =====================================================================
-- 2. TÀI KHOẢN QUẢN TRỊ MẶC ĐỊNH & MODEL AI KHỞI TẠO
--    Lưu ý: password_hash là chuỗi giữ chỗ không đăng nhập được cho tới khi
--    cập nhật bằng BCrypt thật (hoặc chạy dev với DEMO_BOOTSTRAP=true).
-- =====================================================================
INSERT INTO users (username, email, password_hash, full_name, role, is_confirmed) VALUES
('admin', 'admin@ecosnap.vn',
 '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx',
 'Admin EcoSnap', 'admin', TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO admins (user_id, admin_level)
SELECT id, 'super_admin' FROM users WHERE username = 'admin'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO model_versions (version, architecture, runtime, notes, is_active) VALUES
('mobilenetv3_v1.0.0', 'MobileNetV3', 'MediaPipe', 'Phiên bản model khởi tạo đóng gói trong APK.', TRUE)
ON CONFLICT (version) DO UPDATE SET
  notes = EXCLUDED.notes;

-- =====================================================================
-- 3. DANH MỤC HUY HIỆU (BADGES)
-- =====================================================================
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

-- =====================================================================
-- 4. TỪ ĐIỂN VẬT PHẨM TRA CỨU NHANH (ITEMS – GIN pg_trgm)
-- =====================================================================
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

-- =====================================================================
-- 5. ĐIỂM THU GOM RÁC CỘNG ĐỒNG MẪU QUANH TP.HCM / THỦ ĐỨC
-- =====================================================================
WITH admin_ref AS (
  SELECT user_id FROM admins ORDER BY user_id ASC LIMIT 1
)
INSERT INTO collection_points
  (id, name, address, latitude, longitude, opens_at, closes_at, open_days, description, phone, status, approved_by)
SELECT v.id, v.name, v.address, v.lat, v.lng, v.opens_at, v.closes_at, v.open_days, v.description, v.phone, 'approved', a.user_id
FROM admin_ref a
CROSS JOIN (VALUES
  (1, 'Trạm Xanh EcoSnap - Tam Bình',
      '638 Tô Ngọc Vân, P. Tam Bình, TP. Thủ Đức, TP.HCM',
      10.8698, 106.7429, TIME '07:00:00', TIME '20:00:00', '1,2,3,4,5,6,7',
      'Điểm thu gom tổng hợp nhựa, giấy, kim loại và pin cũ. Vui lòng rửa sạch, ép dẹp chai nhựa và lon trước khi giao nộp.',
      '028 3897 1001'),
  (2, 'Điểm Thu Gom Pin & Tái Chế Ngô Chí Quốc',
      '6/20H Đường số 10, Khu phố 3, P. Hiệp Bình, TP. Thủ Đức, TP.HCM',
      10.8655, 106.7295, TIME '07:30:00', TIME '19:30:00', '1,2,3,4,5,6',
      'Có thùng riêng cho pin đã qua sử dụng và rác điện tử nhỏ. Hỗ trợ cân ký và xác nhận điểm EcoSnap tại quầy.',
      '028 3897 1002'),
  (3, 'Trạm Tái Chế Cộng Đồng Bình Triệu',
      '520/1 Quốc lộ 13, P. Hiệp Bình Phước, TP. Thủ Đức, TP.HCM',
      10.8384, 106.7166, TIME '06:30:00', TIME '21:00:00', '1,2,3,4,5,6,7',
      'Nhận phân loại chai thủy tinh, vỏ hộp giấy, lon nhôm và nhựa sạch. Đặt cạnh cổng chính khu dân cư.',
      '028 3897 1003'),
  (4, 'Điểm Xanh An Phú Đông',
      '271/7/3A An Phú Đông 3, P. An Phú Đông, Q.12, TP.HCM',
      10.8621, 106.6974, TIME '08:00:00', TIME '18:00:00', '1,2,3,4,5',
      'Thu gom nhựa tái chế, giấy carton và kim loại gia dụng. Có khu vực tập kết riêng cho rác hữu cơ làm phân bón.',
      NULL),
  (5, 'Nhà Văn Hóa Sinh Viên - Điểm Đổi Rác Xanh',
      'Lưu Hữu Phước, Đông Hòa, Dĩ An, Bình Dương (Khu ĐHQG Thủ Đức)',
      10.8753, 106.8007, TIME '07:00:00', TIME '21:00:00', '1,2,3,4,5,6,7',
      'Trạm thu gom dành cho sinh viên và cư dân quanh Làng Đại học. Nhận pin cũ, giấy vụn, chai nhựa và vỏ lon.',
      '028 3897 1005'),
  (6, 'Việt Nam Tái Chế - Điểm Thu Gom UBND P. Thảo Điền',
      '19 Thảo Điền, P. Thảo Điền, TP. Thủ Đức, TP.HCM',
      10.8035, 106.7336, TIME '08:00:00', TIME '17:00:00', '1,2,3,4,5',
      'Chuyên thu gom pin đã qua sử dụng, rác thải nguy hại hộ gia đình và thiết bị điện tử cỡ nhỏ.',
      '028 3897 1006'),
  (7, 'Trạm Ủ Hữu Cơ & Tái Chế Công Viên Gia Định',
      'Hoàng Minh Giám, P.9, Q. Phú Nhuận, TP.HCM',
      10.8142, 106.6761, TIME '00:00:00', TIME '23:59:59', '1,2,3,4,5,6,7',
      'Thùng phân loại thông minh hoạt động 24/7 tại cổng công viên. Nhận rác hữu cơ sạch, nhựa, giấy và thủy tinh.',
      NULL),
  (8, 'Điểm Thu Gom Xanh Công Viên Tao Đàn',
      '55B Nguyễn Thị Minh Khai, P. Bến Thành, Q.1, TP.HCM',
      10.7745, 106.6924, TIME '06:00:00', TIME '20:00:00', '1,2,3,4,5,6,7',
      'Nhận tất cả nhóm rác tái chế, pin cũ và rác điện tử nhỏ. Đóng gói kỹ thủy tinh vỡ trước khi bỏ vào ngăn riêng.',
      '028 3897 1008')
) AS v(id, name, address, lat, lng, opens_at, closes_at, open_days, description, phone)
ON CONFLICT (id) DO UPDATE SET
  name        = EXCLUDED.name,
  address     = EXCLUDED.address,
  latitude    = EXCLUDED.latitude,
  longitude   = EXCLUDED.longitude,
  opens_at    = EXCLUDED.opens_at,
  closes_at   = EXCLUDED.closes_at,
  open_days   = EXCLUDED.open_days,
  description = EXCLUDED.description,
  phone       = EXCLUDED.phone,
  status      = EXCLUDED.status,
  approved_by = EXCLUDED.approved_by;

-- Đồng bộ sequence sau khi chèn id tường minh 1..8
SELECT setval(
  pg_get_serial_sequence('collection_points', 'id'),
  COALESCE((SELECT MAX(id) FROM collection_points), 1),
  TRUE
);

INSERT INTO point_categories (point_id, category_id)
SELECT p.id, c.id
FROM collection_points p
CROSS JOIN waste_categories c
WHERE (p.id = 1 AND c.code IN ('plastic', 'paper', 'metal', 'battery'))
   OR (p.id = 2 AND c.code IN ('battery', 'electronics', 'plastic', 'metal'))
   OR (p.id = 3 AND c.code IN ('plastic', 'paper', 'metal', 'glass'))
   OR (p.id = 4 AND c.code IN ('plastic', 'paper', 'metal', 'organic'))
   OR (p.id = 5 AND c.code IN ('plastic', 'paper', 'metal', 'battery'))
   OR (p.id = 6 AND c.code IN ('battery', 'electronics'))
   OR (p.id = 7 AND c.code IN ('organic', 'plastic', 'paper', 'glass'))
   OR (p.id = 8 AND c.code IN ('plastic', 'paper', 'metal', 'glass', 'battery', 'electronics'))
ON CONFLICT (point_id, category_id) DO NOTHING;

-- =====================================================================
-- 6. ĐỐI TÁC BÊN THỨ 3 ĐỔI CÂY XANH & TÀI KHOẢN NHÂN SỰ MẪU
-- =====================================================================
INSERT INTO partners
  (code, name, address, phone, latitude, longitude, opens_at, closes_at, open_days, is_active)
VALUES
('ECO_GARDEN_Q1',
 'Eco Garden Quận 1',
 '123 Nguyễn Huệ, P. Bến Nghé, Q.1, TP.HCM',
 '028 3822 6801', 10.7738, 106.7037,
 TIME '08:00:00', TIME '20:30:00', '1,2,3,4,5,6,7', TRUE),
('GREEN_STATION_TD',
 'Vườn Ươm Xanh Làng Đại Học Thủ Đức',
 'Đường Quảng Trường Sáng Tạo, Khu ĐHQG-HCM, P. Đông Hòa, TP. Dĩ An / Thủ Đức',
 '028 3724 6802', 10.8758, 106.8015,
 TIME '07:30:00', TIME '19:30:00', '1,2,3,4,5,6,7', TRUE),
('LEAF_HUB_BT',
 'Leaf Hub Bình Thạnh',
 '215 Điện Biên Phủ, P.15, Q. Bình Thạnh, TP.HCM',
 '028 3512 6803', 10.8016, 106.7114,
 TIME '08:30:00', TIME '20:00:00', '1,2,3,4,5,6', TRUE)
ON CONFLICT (code) DO UPDATE SET
  name      = EXCLUDED.name,
  address   = EXCLUDED.address,
  phone     = EXCLUDED.phone,
  latitude  = EXCLUDED.latitude,
  longitude = EXCLUDED.longitude,
  opens_at  = EXCLUDED.opens_at,
  closes_at = EXCLUDED.closes_at,
  open_days = EXCLUDED.open_days,
  is_active = EXCLUDED.is_active;

INSERT INTO users (username, email, password_hash, full_name, role, is_confirmed) VALUES
('partner_q1', 'manager.q1@ecosnap.vn', '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx', 'Quản lý Eco Garden Q1',    'partner', TRUE),
('staff_q1',   'staff.q1@ecosnap.vn',   '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx', 'Nhân viên Eco Garden Q1',  'partner', TRUE),
('partner_td', 'manager.td@ecosnap.vn', '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx', 'Quản lý Vườn Ươm Thủ Đức', 'partner', TRUE),
('partner_bt', 'manager.bt@ecosnap.vn', '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx', 'Quản lý Leaf Hub BT',      'partner', TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role)
SELECT u.id, p.id, v.staff_code, v.staff_role
FROM (VALUES
  ('partner_q1', 'ECO_GARDEN_Q1',    'NV-Q1-01', 'manager'),
  ('staff_q1',   'ECO_GARDEN_Q1',    'NV-Q1-02', 'staff'),
  ('partner_td', 'GREEN_STATION_TD', 'NV-TD-01', 'manager'),
  ('partner_bt', 'LEAF_HUB_BT',      'NV-BT-01', 'manager')
) AS v(username, partner_code, staff_code, staff_role)
JOIN users u    ON u.username = v.username
JOIN partners p ON p.code = v.partner_code
ON CONFLICT (user_id) DO NOTHING;

-- =====================================================================
-- 7. DANH MỤC CÂY ĐỔI THƯỞNG (PLANTS) & KHO CHẬU CÂY BARCODE (PLANT_ITEMS)
-- =====================================================================
INSERT INTO plants (code, name, description, benefits, care_guide, image_url, points_required, is_active) VALUES
('sen_da_nau',
 'Sen đá mini',
 'Chậu sen đá lá dày xếp hoa hồng nhỏ gọn để bàn học hoặc bàn làm việc.',
 'Trang trí góc học tập xanh mát, dễ chăm sóc, tạo cảm giác thư giãn.',
 'Tưới 1–2 lần/tuần vào gốc khi đất khô hẳn; đặt nơi thoáng mát có nắng nhẹ buổi sáng.',
 '/static/plants/sen_da.png', 60, TRUE),
('xuong_rong_tai_tho',
 'Xương rồng mini',
 'Chậu xương rồng tai thỏ xinh xắn chịu hạn tốt, cao 12–18 cm.',
 'Hợp góc cửa sổ nhiều nắng, điểm nhấn năng động cho bàn làm việc.',
 'Tưới lượng ít mỗi 7–10 ngày; tránh để đọng nước trên thân cây.',
 '/static/plants/xuong_rong.png', 80, TRUE),
('trau_ba_de_vuong',
 'Trầu bà xanh',
 'Lá hình tim xanh mướt bóng đẹp, sinh trưởng khỏe trong phòng máy lạnh.',
 'Hấp thụ formaldehyde và bụi mịn nhẹ, mang lại không gian tươi mới.',
 'Tưới ẩm nhẹ 2 lần/tuần và lau lá định kỳ; phơi nắng nhẹ 1–2 giờ mỗi tuần.',
 '/static/plants/trau_ba.png', 120, TRUE),
('luoi_ho_mini',
 'Lưỡi hổ để bàn',
 'Lá dài thẳng đứng, viền vàng sắc nét, cao 25–35 cm.',
 'Lọc không khí, nhả oxy ban đêm – rất hợp đặt phòng ngủ hoặc bàn làm việc.',
 'Tưới 1–2 tuần/lần, chịu bóng râm bán phần rất tốt, tránh ngập úng.',
 '/static/plants/luoi_ho.png', 150, TRUE),
('lan_y_mini',
 'Lan ý (Peace Lily)',
 'Tán lá xanh đậm thanh lịch kèm hoa trắng tinh khôi.',
 'Cân bằng độ ẩm phòng điều hòa và lọc các hợp chất hữu cơ bay hơi.',
 'Giữ đất ẩm vừa phải, tưới 2–3 lần/tuần, đặt nơi ánh sáng tán xạ.',
 '/static/plants/lan_y.png', 180, TRUE),
('kim_ngan_de_ban',
 'Kim tiền mini',
 'Thân mọng khỏe khoắn, lá kép xanh bóng mọc đối xứng.',
 'Biểu tượng may mắn, bền bỉ, sống khỏe trong điều kiện ánh sáng văn phòng.',
 'Tưới vừa đủ ẩm 1 lần/tuần; đặt nơi thoáng sáng tự nhiên.',
 '/static/plants/kim_tien.png', 200, TRUE),
('phat_tai_bup_sen',
 'Phát tài búp sen',
 'Thân đốt xanh gọn gàng, tán lá xòe đều dạng búp sen.',
 'Tạo sinh khí tươi tắn cho bàn học, có thể trồng đất hoặc thủy sinh.',
 'Tưới 2 lần/tuần, tránh nắng gắt trực tiếp buổi trưa.',
 '/static/plants/phat_tai.png', 250, TRUE),
('cau_tieu_tram',
 'Cau tiểu trâm',
 'Bụi lá kép mảnh mai xanh mướt giống cây dừa cảnh thu nhỏ.',
 'Thanh lọc bụi mịn và tạo mảng xanh dịu mắt trước màn hình máy tính.',
 'Tưới phun sương 2–3 lần/tuần, ưa mát và ánh sáng nhẹ.',
 '/static/plants/cau_tieu_tram.png', 300, TRUE)
ON CONFLICT (code) DO UPDATE SET
  name            = EXCLUDED.name,
  description     = EXCLUDED.description,
  benefits        = EXCLUDED.benefits,
  care_guide      = EXCLUDED.care_guide,
  image_url       = EXCLUDED.image_url,
  points_required = EXCLUDED.points_required,
  is_active       = EXCLUDED.is_active;

-- Dùng ON CONFLICT (barcode) DO NOTHING để không bao giờ ghi đè trạng thái cây đã đổi thật
INSERT INTO plant_items (plant_id, partner_id, barcode, status)
SELECT pl.id, pt.id, v.barcode, 'available'
FROM (VALUES
  -- Kho Eco Garden Quận 1
  ('sen_da_nau',         'ECO_GARDEN_Q1',    'ECO-SD-Q1-0001'),
  ('sen_da_nau',         'ECO_GARDEN_Q1',    'ECO-SD-Q1-0002'),
  ('sen_da_nau',         'ECO_GARDEN_Q1',    'ECO-SD-Q1-0003'),
  ('xuong_rong_tai_tho', 'ECO_GARDEN_Q1',    'ECO-XR-Q1-0001'),
  ('xuong_rong_tai_tho', 'ECO_GARDEN_Q1',    'ECO-XR-Q1-0002'),
  ('luoi_ho_mini',       'ECO_GARDEN_Q1',    'ECO-LH-Q1-0001'),
  ('trau_ba_de_vuong',   'ECO_GARDEN_Q1',    'ECO-TB-Q1-0001'),
  -- Kho Vườn Ươm Xanh Làng Đại Học Thủ Đức
  ('sen_da_nau',         'GREEN_STATION_TD', 'ECO-SD-TD-0001'),
  ('sen_da_nau',         'GREEN_STATION_TD', 'ECO-SD-TD-0002'),
  ('sen_da_nau',         'GREEN_STATION_TD', 'ECO-SD-TD-0003'),
  ('xuong_rong_tai_tho', 'GREEN_STATION_TD', 'ECO-XR-TD-0001'),
  ('luoi_ho_mini',       'GREEN_STATION_TD', 'ECO-LH-TD-0001'),
  ('luoi_ho_mini',       'GREEN_STATION_TD', 'ECO-LH-TD-0002'),
  ('trau_ba_de_vuong',   'GREEN_STATION_TD', 'ECO-TB-TD-0001'),
  -- Kho Leaf Hub Bình Thạnh
  ('sen_da_nau',         'LEAF_HUB_BT',      'ECO-SD-BT-0001'),
  ('luoi_ho_mini',       'LEAF_HUB_BT',      'ECO-LH-BT-0001'),
  ('kim_ngan_de_ban',    'LEAF_HUB_BT',      'ECO-KN-BT-0001'),
  ('kim_ngan_de_ban',    'LEAF_HUB_BT',      'ECO-KN-BT-0002')
) AS v(plant_code, partner_code, barcode)
JOIN plants   pl ON pl.code = v.plant_code
JOIN partners pt ON pt.code = v.partner_code
ON CONFLICT (barcode) DO NOTHING;
