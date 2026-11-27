-- EcoSnap – MySQL schema (multi-user production ready)
-- Chạy: mysql -u root -p < database/schema.sql

CREATE DATABASE IF NOT EXISTS ecosnap
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE ecosnap;

CREATE TABLE IF NOT EXISTS users (
  id            INT           NOT NULL AUTO_INCREMENT,
  username      VARCHAR(50)   NOT NULL,
  email         VARCHAR(100)  NOT NULL,
  password_hash VARCHAR(255)  NOT NULL COMMENT 'bcrypt hash – không lưu plain text',
  full_name     VARCHAR(100)  NULL,
  avatar_url    VARCHAR(500)  NULL,
  role          ENUM('user','admin') NOT NULL DEFAULT 'user',
  total_points  INT           NOT NULL DEFAULT 0,
  created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

  PRIMARY KEY (id),
  UNIQUE KEY uq_username (username),
  UNIQUE KEY uq_email    (email),
  INDEX idx_role         (role),
  INDEX idx_total_points (total_points DESC) COMMENT 'leaderboard ORDER BY'
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sessions (
  id          INT          NOT NULL AUTO_INCREMENT,
  user_id     INT          NOT NULL,
  token_hash  VARCHAR(255) NOT NULL COMMENT 'SHA-256 của JWT raw string',
  device_info VARCHAR(255) NULL     COMMENT 'User-Agent rút gọn (tùy chọn)',
  expires_at  DATETIME     NOT NULL,
  revoked     TINYINT(1)   NOT NULL DEFAULT 0,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,

  PRIMARY KEY (id),
  UNIQUE KEY uq_token (token_hash),
  INDEX idx_user_sessions (user_id, revoked, expires_at),
  CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS waste_categories (
  id             INT          NOT NULL AUTO_INCREMENT,
  code           VARCHAR(30)  NOT NULL COMMENT 'Trùng nhãn TFLite: plastic, paper, metal…',
  name           VARCHAR(100) NOT NULL COMMENT 'Tên hiển thị tiếng Việt',
  official_group ENUM('recyclable','food','other') NOT NULL,
  is_hazardous   TINYINT(1)   NOT NULL DEFAULT 0,
  disposal_guide TEXT         NULL,
  icon_url       VARCHAR(500) NULL,
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

  PRIMARY KEY (id),
  UNIQUE KEY uq_code (code)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS scans (
  id            INT          NOT NULL AUTO_INCREMENT,
  user_id       INT          NOT NULL,
  category_id   INT          NOT NULL,
  confidence    FLOAT        NOT NULL DEFAULT 0,
  image_path    VARCHAR(255) NULL,
  points_earned INT          NOT NULL DEFAULT 0,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at    DATETIME     NULL     COMMENT 'NULL = chưa xóa; soft delete',

  PRIMARY KEY (id),
  INDEX idx_scans_user_created (user_id, created_at DESC),
  INDEX idx_scans_category     (category_id),
  INDEX idx_scans_deleted      (deleted_at),
  CONSTRAINT fk_scans_user     FOREIGN KEY (user_id)     REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_scans_category FOREIGN KEY (category_id) REFERENCES waste_categories(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS daily_scan_limits (
  user_id      INT  NOT NULL,
  scan_date    DATE NOT NULL,
  scan_count   INT  NOT NULL DEFAULT 0 COMMENT 'Tổng lần quét trong ngày',
  points_today INT  NOT NULL DEFAULT 0 COMMENT 'Điểm kiếm được hôm nay',

  PRIMARY KEY (user_id, scan_date),
  CONSTRAINT fk_daily_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- 6. ITEMS – tra cứu vật phẩm với FULLTEXT search
-- ============================================================
CREATE TABLE IF NOT EXISTS items (
  id          INT          NOT NULL AUTO_INCREMENT,
  category_id INT          NOT NULL,
  name        VARCHAR(100) NOT NULL,
  keywords    VARCHAR(255) NULL COMMENT 'Từ khóa phụ, cách nhau bằng dấu cách',
  note        TEXT         NULL,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

  PRIMARY KEY (id),
  INDEX idx_items_category (category_id),
  FULLTEXT INDEX ft_items (name, keywords) COMMENT 'Tìm kiếm: MATCH(name,keywords) AGAINST(? IN BOOLEAN MODE)',
  CONSTRAINT fk_items_category FOREIGN KEY (category_id) REFERENCES waste_categories(id)
) ENGINE=InnoDB;

-- ============================================================
-- 7. COLLECTION_POINTS – spatial index + giờ mở cửa có cấu trúc
-- ============================================================
CREATE TABLE IF NOT EXISTS collection_points (
  id           INT          NOT NULL AUTO_INCREMENT,
  name         VARCHAR(150) NOT NULL,
  address      VARCHAR(255) NULL,
  latitude     DOUBLE       NOT NULL,
  longitude    DOUBLE       NOT NULL,
  -- Cột POINT để dùng ST_Distance_Sphere và SPATIAL INDEX (nhanh hơn Haversine thuần)
  location     POINT        NOT NULL SRID 4326,
  -- Giờ mở cửa có cấu trúc → có thể lọc "đang mở lúc này"
  opens_at     TIME         NULL     COMMENT 'VD: 08:00:00',
  closes_at    TIME         NULL     COMMENT 'VD: 17:00:00',
  open_days    VARCHAR(20)  NULL     COMMENT '1=T2 … 7=CN, VD: "1,2,3,4,5"',
  status       ENUM('pending','approved','rejected') NOT NULL DEFAULT 'approved',
  suggested_by INT          NULL,
  approved_by  INT          NULL     COMMENT 'Admin đã duyệt điểm này',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

  PRIMARY KEY (id),
  SPATIAL INDEX sp_location (location),
  INDEX idx_cp_status       (status),
  INDEX idx_cp_suggested_by (suggested_by),
  CONSTRAINT fk_cp_suggested FOREIGN KEY (suggested_by) REFERENCES users(id) ON DELETE SET NULL,
  CONSTRAINT fk_cp_approved  FOREIGN KEY (approved_by)  REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB;

-- ============================================================
-- 8. POINT_CATEGORIES – N–N giữa collection_points và waste_categories
-- ============================================================
CREATE TABLE IF NOT EXISTS point_categories (
  point_id    INT NOT NULL,
  category_id INT NOT NULL,

  PRIMARY KEY (point_id, category_id),
  INDEX idx_pc_category (category_id),
  CONSTRAINT fk_pc_point    FOREIGN KEY (point_id)    REFERENCES collection_points(id) ON DELETE CASCADE,
  CONSTRAINT fk_pc_category FOREIGN KEY (category_id) REFERENCES waste_categories(id)  ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- 9. BADGES – định nghĩa huy hiệu thành tích
-- ============================================================
CREATE TABLE IF NOT EXISTS badges (
  id               INT          NOT NULL AUTO_INCREMENT,
  code             VARCHAR(50)  NOT NULL,
  name             VARCHAR(100) NOT NULL,
  description      TEXT         NULL,
  icon_url         VARCHAR(500) NULL,
  condition_type   ENUM('total_scans','total_points','streak_days','category_scans') NOT NULL,
  condition_value  INT          NOT NULL COMMENT 'Ngưỡng đạt huy hiệu',

  PRIMARY KEY (id),
  UNIQUE KEY uq_badge_code (code)
) ENGINE=InnoDB;

-- ============================================================
-- 10. USER_BADGES – N–N users ↔ badges
-- ============================================================
CREATE TABLE IF NOT EXISTS user_badges (
  user_id    INT      NOT NULL,
  badge_id   INT      NOT NULL,
  earned_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

  PRIMARY KEY (user_id, badge_id),
  CONSTRAINT fk_ub_user  FOREIGN KEY (user_id)  REFERENCES users(id)   ON DELETE CASCADE,
  CONSTRAINT fk_ub_badge FOREIGN KEY (badge_id) REFERENCES badges(id)  ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- TRIGGERS – tự đồng bộ total_points, không cần xử lý thủ công ở server
-- ============================================================
DROP TRIGGER IF EXISTS trg_scan_insert;
DROP TRIGGER IF EXISTS trg_scan_soft_delete;

DELIMITER $$

-- Cộng điểm và cập nhật daily_scan_limits khi INSERT scan mới
CREATE TRIGGER trg_scan_insert
AFTER INSERT ON scans
FOR EACH ROW
BEGIN
  IF NEW.points_earned > 0 AND NEW.deleted_at IS NULL THEN
    UPDATE users
      SET total_points = total_points + NEW.points_earned
    WHERE id = NEW.user_id;

    INSERT INTO daily_scan_limits (user_id, scan_date, scan_count, points_today)
      VALUES (NEW.user_id, DATE(NEW.created_at), 1, NEW.points_earned)
    ON DUPLICATE KEY UPDATE
      scan_count   = scan_count   + 1,
      points_today = points_today + NEW.points_earned;
  END IF;
END$$

-- Trừ điểm khi soft-delete (deleted_at: NULL → timestamp)
CREATE TRIGGER trg_scan_soft_delete
BEFORE UPDATE ON scans
FOR EACH ROW
BEGIN
  IF OLD.deleted_at IS NULL AND NEW.deleted_at IS NOT NULL THEN
    UPDATE users
      SET total_points = GREATEST(0, total_points - OLD.points_earned)
    WHERE id = OLD.user_id;
  END IF;
END$$

DELIMITER ;
