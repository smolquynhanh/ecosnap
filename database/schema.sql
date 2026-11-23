-- EcoSnap – MySQL schema (khớp với ERD trong docs/erd.md)
-- Chạy: mysql -u root -p < database/schema.sql

CREATE DATABASE IF NOT EXISTS ecosnap
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE ecosnap;

CREATE TABLE IF NOT EXISTS users (
  id            INT AUTO_INCREMENT PRIMARY KEY,
  username      VARCHAR(50)  NOT NULL UNIQUE,
  email         VARCHAR(100) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  full_name     VARCHAR(100) NULL,
  total_points  INT NOT NULL DEFAULT 0,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS waste_categories (
  id             INT AUTO_INCREMENT PRIMARY KEY,
  code           VARCHAR(30)  NOT NULL UNIQUE,          -- trùng nhãn (label) của mô hình TFLite
  name           VARCHAR(100) NOT NULL,
  official_group ENUM('recyclable','food','other') NOT NULL,
  is_hazardous   TINYINT(1) NOT NULL DEFAULT 0,
  disposal_guide TEXT NULL
) ENGINE=InnoDB;

-- Lưu ĐƯỜNG DẪN TƯƠNG ĐỐI của ảnh (image_path), không lưu URL đầy đủ,
-- vì địa chỉ server (ngrok / IP LAN) thay đổi giữa các lần demo.
CREATE TABLE IF NOT EXISTS scans (
  id            INT AUTO_INCREMENT PRIMARY KEY,
  user_id       INT NOT NULL,
  category_id   INT NOT NULL,
  confidence    FLOAT NOT NULL,
  image_path    VARCHAR(255) NULL,
  points_earned INT NOT NULL DEFAULT 0,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_scans_user     FOREIGN KEY (user_id)     REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_scans_category FOREIGN KEY (category_id) REFERENCES waste_categories(id),
  INDEX idx_scans_user_created (user_id, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS items (
  id          INT AUTO_INCREMENT PRIMARY KEY,
  category_id INT NOT NULL,
  name        VARCHAR(100) NOT NULL,
  keywords    VARCHAR(255) NULL,
  note        TEXT NULL,
  CONSTRAINT fk_items_category FOREIGN KEY (category_id) REFERENCES waste_categories(id),
  INDEX idx_items_name (name)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS collection_points (
  id           INT AUTO_INCREMENT PRIMARY KEY,
  name         VARCHAR(150) NOT NULL,
  address      VARCHAR(255) NULL,
  latitude     DOUBLE NOT NULL,
  longitude    DOUBLE NOT NULL,
  open_hours   VARCHAR(100) NULL,
  status       ENUM('pending','approved') NOT NULL DEFAULT 'approved',
  suggested_by INT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_points_user FOREIGN KEY (suggested_by) REFERENCES users(id) ON DELETE SET NULL,
  INDEX idx_points_geo (latitude, longitude)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS point_categories (
  point_id    INT NOT NULL,
  category_id INT NOT NULL,
  PRIMARY KEY (point_id, category_id),
  CONSTRAINT fk_pc_point    FOREIGN KEY (point_id)    REFERENCES collection_points(id) ON DELETE CASCADE,
  CONSTRAINT fk_pc_category FOREIGN KEY (category_id) REFERENCES waste_categories(id) ON DELETE CASCADE
) ENGINE=InnoDB;
