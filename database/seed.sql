-- Dữ liệu mẫu tối thiểu để chạy được POST /scans.
-- Cột `code` phải TRÙNG với nhãn trong labels.txt của mô hình TFLite.
-- LƯU Ý: hãy đối chiếu cột official_group với văn bản hướng dẫn kỹ thuật
-- 9368/BTNMT-KSONMT trước khi đưa vào báo cáo.
USE ecosnap;

INSERT INTO waste_categories (code, name, official_group, is_hazardous, disposal_guide) VALUES
('plastic', 'Nhựa tái chế',            'recyclable', 0, 'Tráng rửa sạch, để ráo, bóp dẹp rồi bỏ vào thùng rác tái chế.'),
('paper',   'Giấy / Carton',           'recyclable', 0, 'Giữ khô ráo, gấp gọn và tách khỏi rác thực phẩm. Giấy ướt hoặc dính dầu mỡ thường không tái chế được.'),
('metal',   'Kim loại',                'recyclable', 0, 'Tráng sơ, ép dẹp lon nếu được rồi bỏ vào thùng rác tái chế.'),
('glass',   'Thủy tinh',               'recyclable', 0, 'Tráng sạch rồi bỏ vào thùng rác tái chế. Nếu bị vỡ, gói kỹ bằng giấy dày để tránh đứt tay.'),
('organic', 'Rác hữu cơ / thực phẩm',  'food',       0, 'Bỏ vào túi hoặc thùng riêng cho chất thải thực phẩm; có thể tận dụng ủ phân compost.'),
('battery', 'Pin cũ / Rác nguy hại',   'other',      1, 'Không bỏ chung với rác sinh hoạt. Gom riêng và mang đến điểm thu gom pin/rác nguy hại gần nhất (xem tab Bản đồ).')
ON DUPLICATE KEY UPDATE name = VALUES(name);
