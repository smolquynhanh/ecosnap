-- EcoSnap – seed data v2
-- Cột `code` phải TRÙNG với nhãn trong labels.txt của mô hình TFLite.
-- LƯU Ý: đối chiếu official_group với văn bản 9368/BTNMT-KSONMT trước khi báo cáo.
USE ecosnap;

-- ============================================================
-- 1. Waste categories (ánh xạ nhãn TFLite)
-- ============================================================
INSERT INTO waste_categories (code, name, official_group, is_hazardous, disposal_guide) VALUES
('plastic',     'Nhựa tái chế',           'recyclable', 0, 'Tráng rửa sạch, để ráo, bóp dẹp rồi bỏ vào thùng rác tái chế.'),
('paper',       'Giấy / Carton',          'recyclable', 0, 'Giữ khô ráo, gấp gọn và tách khỏi rác thực phẩm. Giấy ướt hoặc dính dầu mỡ thường không tái chế được.'),
('metal',       'Kim loại',               'recyclable', 0, 'Tráng sơ, ép dẹp lon nếu được rồi bỏ vào thùng rác tái chế.'),
('glass',       'Thủy tinh',              'recyclable', 0, 'Tráng sạch rồi bỏ vào thùng rác tái chế. Nếu bị vỡ, gói kỹ bằng giấy dày để tránh đứt tay.'),
('organic',     'Rác hữu cơ / thực phẩm','food',       0, 'Bỏ vào túi hoặc thùng riêng cho chất thải thực phẩm; có thể tận dụng ủ phân compost.'),
('battery',     'Pin cũ / Rác nguy hại',  'other',      1, 'NGUY HẠI – Không bỏ chung với rác sinh hoạt. Gom riêng và mang đến điểm thu gom pin gần nhất.'),
('electronics', 'Rác điện tử',            'other',      1, 'NGUY HẠI – Mang đến trung tâm bảo hành hoặc điểm thu gom e-waste.'),
('general',     'Rác sinh hoạt khác',     'other',      0, 'Bỏ vào thùng rác thông thường.')
ON DUPLICATE KEY UPDATE name = VALUES(name), disposal_guide = VALUES(disposal_guide);

-- ============================================================
-- 2. Admin user mặc định (đổi password_hash trước khi deploy)
--    Hash bên dưới = bcrypt("admin@ecosnap2024", saltRounds=10)
-- ============================================================
INSERT IGNORE INTO users (username, email, password_hash, full_name, role) VALUES
('admin', 'admin@ecosnap.vn',
 '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx',
 'Admin EcoSnap', 'admin');

-- ============================================================
-- 3. Huy hiệu thành tích
-- ============================================================
INSERT INTO badges (code, name, description, condition_type, condition_value) VALUES
('first_scan',     'Mầm Xanh',         'Thực hiện lần quét đầu tiên',       'total_scans',  1),
('scan_10',        'Người Phân Loại',   'Thực hiện 10 lần quét',             'total_scans',  10),
('scan_50',        'Chiến Binh Xanh',   'Thực hiện 50 lần quét',             'total_scans',  50),
('scan_200',       'Đại Sứ Xanh',       'Thực hiện 200 lần quét',            'total_scans',  200),
('points_100',     'Điểm Xanh 100',     'Tích lũy 100 điểm xanh',           'total_points', 100),
('points_500',     'Điểm Xanh 500',     'Tích lũy 500 điểm xanh',           'total_points', 500),
('hazardous_hero', 'Người Hùng Pin',    'Phân loại đúng 5 lần rác nguy hại','category_scans', 5)
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- ============================================================
-- 4. Điểm thu gom mẫu (TP.HCM)
-- ============================================================
INSERT INTO collection_points
  (name, address, latitude, longitude, location, opens_at, closes_at, open_days, status)
VALUES
(
  'Điểm thu gom pin cũ Quận 1',
  '123 Nguyễn Huệ, Phường Bến Nghé, Quận 1, TP.HCM',
  10.7769, 106.7009,
  ST_SRID(ST_GeomFromText('POINT(106.7009 10.7769)'), 4326),
  '08:00:00', '17:00:00', '1,2,3,4,5',
  'approved'
),
(
  'Trạm tái chế nhựa Quận 3',
  '45 Võ Thị Sáu, Phường 6, Quận 3, TP.HCM',
  10.7801, 106.6887,
  ST_SRID(ST_GeomFromText('POINT(106.6887 10.7801)'), 4326),
  '07:00:00', '18:00:00', '1,2,3,4,5,6',
  'approved'
);

-- Liên kết điểm thu gom với loại rác
INSERT IGNORE INTO point_categories (point_id, category_id)
SELECT cp.id, wc.id
FROM collection_points cp, waste_categories wc
WHERE cp.name = 'Điểm thu gom pin cũ Quận 1' AND wc.code IN ('battery','electronics');

INSERT IGNORE INTO point_categories (point_id, category_id)
SELECT cp.id, wc.id
FROM collection_points cp, waste_categories wc
WHERE cp.name = 'Trạm tái chế nhựa Quận 3' AND wc.code IN ('plastic','paper','metal','glass');

-- ============================================================
-- 5. Items tra cứu mẫu
-- ============================================================
INSERT INTO items (category_id, name, keywords, note)
SELECT wc.id, v.name, v.keywords, v.note
FROM waste_categories wc
JOIN (VALUES
  ('plastic', 'Chai nhựa PET',    'chai nuoc pet bottle',      'Rửa sạch, bóc nhãn trước khi bỏ.'),
  ('plastic', 'Túi nilon',        'tui nilon plastic bag',     'Giảm thiểu sử dụng; nếu bỏ thì phải sạch.'),
  ('plastic', 'Ly nhựa trà sữa',  'ly nhua cup tra sua',       'Rửa sạch, bỏ ống hút riêng.'),
  ('paper',   'Hộp sữa giấy',     'hop sua giay carton milk',  'Mở ra, rửa sạch, để khô rồi bỏ.'),
  ('paper',   'Báo cũ',           'bao bao chi newspaper',     'Giữ khô, không nhàu nát.'),
  ('metal',   'Lon bia / nước ngọt', 'lon bia can beer soda',  'Ép dẹp để tiết kiệm thể tích.'),
  ('battery', 'Pin AA / AAA',     'pin aa aaa alkaline',       'Không bỏ chung rác thường. Mang đến điểm thu gom pin.'),
  ('battery', 'Pin điện thoại',   'pin dien thoai lithium',    'Nguy hại – mang đến trung tâm bảo hành.')
) AS v(category_code, name, keywords, note) ON wc.code = v.category_code
ON DUPLICATE KEY UPDATE keywords = VALUES(keywords);
