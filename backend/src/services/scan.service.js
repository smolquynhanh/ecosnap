const pool = require('../config/db');
const env = require('../config/env');
const HttpError = require('../utils/httpError');
const storage = require('./storage.service');

/**
 * Lưu một lần quét + cộng điểm.
 * Quy tắc: chỉ cộng điểm khi confidence >= minConfidence và hôm nay chưa quá dailyScanLimit.
 * Vượt mức vẫn lưu lịch sử nhưng points_earned = 0 và daily_limit_reached = true.
 *
 * total_points được cập nhật tự động qua trigger trg_scan_insert trong DB.
 * Giới hạn ngày đọc từ bảng daily_scan_limits (O(1)) thay vì COUNT trên scans.
 */
async function createScan({ userId, categoryCode, confidence, file }) {
  const [cats] = await pool.query(
    'SELECT id, code, name FROM waste_categories WHERE code = ?',
    [categoryCode]
  );
  if (!cats.length) {
    throw new HttpError(400, 'INVALID_CATEGORY', 'category_code không tồn tại');
  }
  const category = cats[0];

  const imagePath = await storage.saveScanImage(file.buffer, file.mimetype);

  const conn = await pool.getConnection();
  try {
    await conn.beginTransaction();

    // Khóa dòng user để hai request đồng thời không cùng vượt giới hạn ngày.
    await conn.query('SELECT id FROM users WHERE id = ? FOR UPDATE', [userId]);

    // Đọc daily_scan_limits (O(1)) thay vì COUNT(*) trên toàn bảng scans.
    const [[limitRow]] = await conn.query(
      'SELECT scan_count, points_today FROM daily_scan_limits WHERE user_id = ? AND scan_date = CURDATE()',
      [userId]
    );
    const todayCount = limitRow ? limitRow.scan_count : 0;

    const eligible = confidence >= env.scan.minConfidence;
    const underLimit = todayCount < env.scan.dailyScanLimit;
    const points = eligible && underLimit ? env.scan.pointsPerScan : 0;
    const dailyLimitReached = eligible && !underLimit;

    // INSERT – trigger trg_scan_insert tự cập nhật users.total_points và daily_scan_limits.
    const [ins] = await conn.query(
      `INSERT INTO scans (user_id, category_id, confidence, image_path, points_earned)
       VALUES (?, ?, ?, ?, ?)`,
      [userId, category.id, confidence, imagePath, points]
    );

    const [[row]] = await conn.query(
      `SELECT s.id, s.confidence, s.image_path, s.points_earned, s.created_at, u.total_points
       FROM scans s JOIN users u ON u.id = s.user_id
       WHERE s.id = ?`,
      [ins.insertId]
    );

    await conn.commit();

    return {
      scan: {
        id: row.id,
        category: { code: category.code, name: category.name },
        confidence: row.confidence,
        image_url: storage.urlFor(row.image_path),
        points_earned: row.points_earned,
        created_at: row.created_at,
      },
      total_points: row.total_points,
      daily_limit_reached: dailyLimitReached,
    };
  } catch (err) {
    await conn.rollback();
    await storage.remove(imagePath); // không để lại ảnh mồ côi nếu ghi DB thất bại
    throw err;
  } finally {
    conn.release();
  }
}

/**
 * Soft-delete một lần quét.
 * Trigger trg_scan_soft_delete sẽ tự trừ điểm khỏi users.total_points.
 */
async function deleteScan({ scanId, userId }) {
  const [rows] = await pool.query(
    'SELECT id, points_earned, deleted_at FROM scans WHERE id = ? AND user_id = ?',
    [scanId, userId]
  );
  if (!rows.length) {
    throw new HttpError(404, 'SCAN_NOT_FOUND', 'Không tìm thấy lần quét');
  }
  if (rows[0].deleted_at !== null) {
    throw new HttpError(404, 'SCAN_NOT_FOUND', 'Không tìm thấy lần quét');
  }

  // Cập nhật deleted_at → trigger trg_scan_soft_delete tự trừ điểm.
  await pool.query('UPDATE scans SET deleted_at = NOW() WHERE id = ?', [scanId]);
}

/**
 * Lấy lịch sử quét (chỉ bản ghi chưa bị xóa).
 */
async function listScans({ userId, page = 1, limit = 20, from, to }) {
  const offset = (page - 1) * limit;
  const params = [userId];
  let dateFilter = '';

  if (from) { dateFilter += ' AND s.created_at >= ?'; params.push(from); }
  if (to)   { dateFilter += ' AND s.created_at <= ?'; params.push(to);   }

  const [[{ total }]] = await pool.query(
    `SELECT COUNT(*) AS total FROM scans s
     WHERE s.user_id = ? AND s.deleted_at IS NULL${dateFilter}`,
    params
  );

  const data = await pool.query(
    `SELECT s.id, s.confidence, s.image_path, s.points_earned, s.created_at,
            wc.code AS category_code, wc.name AS category_name
     FROM scans s
     JOIN waste_categories wc ON wc.id = s.category_id
     WHERE s.user_id = ? AND s.deleted_at IS NULL${dateFilter}
     ORDER BY s.created_at DESC
     LIMIT ? OFFSET ?`,
    [...params, limit, offset]
  );

  return { page, limit, total, data: data[0] };
}

module.exports = { createScan, deleteScan, listScans };
