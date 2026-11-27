USE ecosnap;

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

INSERT IGNORE INTO users (username, email, password_hash, full_name, role) VALUES
('admin', 'admin@ecosnap.vn',
 '$2b$10$placeholder_replace_before_deploy_xxxxxxxxxxxxxxxxxxxxxxxxx',
 'Admin EcoSnap', 'admin');

INSERT INTO badges (code, name, description, condition_type, condition_value) VALUES
('first_scan',     'Mầm Xanh',         'Thực hiện lần quét đầu tiên',       'total_scans',  1),
('scan_10',        'Người Phân Loại',   'Thực hiện 10 lần quét',             'total_scans',  10),
('scan_50',        'Chiến Binh Xanh',   'Thực hiện 50 lần quét',             'total_scans',  50),
('scan_200',       'Đại Sứ Xanh',       'Thực hiện 200 lần quét',            'total_scans',  200),
('points_100',     'Điểm Xanh 100',     'Tích lũy 100 điểm xanh',           'total_points', 100),
('points_500',     'Điểm Xanh 500',     'Tích lũy 500 điểm xanh',           'total_points', 500),
('hazardous_hero', 'Người Hùng Pin',    'Phân loại đúng 5 lần rác nguy hại','category_scans', 5)
ON DUPLICATE KEY UPDATE name = VALUES(name);
