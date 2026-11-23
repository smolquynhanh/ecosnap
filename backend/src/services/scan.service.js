const pool = require('../config/db');
const env = require('../config/env');
const HttpError = require('../utils/httpError');
const storage = require('./storage.service');

/**
 * Lưu một lần quét + cộng điểm.
 * Quy tắc: chỉ cộng điểm khi confidence >= minConfidence và hôm nay chưa quá dailyScanLimit.
 * Vượt mức vẫn lưu lịch sử nhưng points_earned = 0 và daily_limit_reached = true.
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

    const [[{ cnt }]] = await conn.query(
      `SELECT COUNT(*) AS cnt FROM scans
       WHERE user_id = ? AND points_earned > 0 AND created_at >= CURDATE()`,
      [userId]
    );

    const eligible = confidence >= env.scan.minConfidence;
    const underLimit = cnt < env.scan.dailyScanLimit;
    const points = eligible && underLimit ? env.scan.pointsPerScan : 0;
    const dailyLimitReached = eligible && !underLimit;

    const [ins] = await conn.query(
      `INSERT INTO scans (user_id, category_id, confidence, image_path, points_earned)
       VALUES (?, ?, ?, ?, ?)`,
      [userId, category.id, confidence, imagePath, points]
    );

    if (points > 0) {
      await conn.query('UPDATE users SET total_points = total_points + ? WHERE id = ?', [points, userId]);
    }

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

module.exports = { createScan };
