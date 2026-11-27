const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const crypto = require('crypto');
const pool = require('../config/db');
const env = require('../config/env');
const HttpError = require('../utils/httpError');

function signToken(userId) {
  return jwt.sign({ sub: userId }, env.jwt.secret, { expiresIn: env.jwt.expiresIn });
}

/** Lưu session vào DB để hỗ trợ logout thực sự và multi-device. */
async function saveSession(conn, userId, token, deviceInfo) {
  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  // Tính expires_at từ expiresIn (ví dụ "7d" → +7 ngày)
  const ms = parseDuration(env.jwt.expiresIn);
  const expiresAt = new Date(Date.now() + ms);
  await conn.query(
    'INSERT INTO sessions (user_id, token_hash, device_info, expires_at) VALUES (?, ?, ?, ?)',
    [userId, tokenHash, deviceInfo || null, expiresAt]
  );
}

/** Chuyển "7d", "24h", "60m" → milliseconds. */
function parseDuration(str) {
  const map = { d: 86400000, h: 3600000, m: 60000, s: 1000 };
  const m = String(str).match(/^(\d+)([dhms])$/);
  return m ? parseInt(m[1]) * (map[m[2]] || 1000) : 7 * 86400000;
}

// Không bao giờ trả password_hash ra ngoài.
function toPublicUser(row) {
  return {
    id: row.id,
    username: row.username,
    email: row.email,
    full_name: row.full_name,
    avatar_url: row.avatar_url || null,
    role: row.role,
    total_points: row.total_points,
  };
}

async function register({ username, email, password, fullName, deviceInfo }) {
  const [dup] = await pool.query(
    'SELECT id FROM users WHERE username = ? OR email = ? LIMIT 1',
    [username, email]
  );
  if (dup.length) {
    throw new HttpError(409, 'USER_EXISTS', 'Tên đăng nhập hoặc email đã tồn tại');
  }

  const passwordHash = await bcrypt.hash(password, 10);
  const conn = await pool.getConnection();
  try {
    await conn.beginTransaction();

    let insertId;
    try {
      const [result] = await conn.query(
        'INSERT INTO users (username, email, password_hash, full_name) VALUES (?, ?, ?, ?)',
        [username, email, passwordHash, fullName]
      );
      insertId = result.insertId;
    } catch (err) {
      // Hai người đăng ký cùng lúc có thể lọt qua bước kiểm tra trên, UNIQUE trong DB sẽ chặn.
      if (err.code === 'ER_DUP_ENTRY') {
        throw new HttpError(409, 'USER_EXISTS', 'Tên đăng nhập hoặc email đã tồn tại');
      }
      throw err;
    }

    const token = signToken(insertId);
    await saveSession(conn, insertId, token, deviceInfo);

    const [[user]] = await conn.query('SELECT * FROM users WHERE id = ?', [insertId]);
    await conn.commit();

    return { user: toPublicUser(user), token };
  } catch (err) {
    await conn.rollback();
    throw err;
  } finally {
    conn.release();
  }
}

async function login({ username, password, deviceInfo }) {
  const [rows] = await pool.query('SELECT * FROM users WHERE username = ? LIMIT 1', [username]);
  const user = rows[0];

  // Cùng một thông báo cho "sai tên" và "sai mật khẩu" để không lộ tài khoản nào tồn tại.
  const ok = user && (await bcrypt.compare(password, user.password_hash));
  if (!ok) {
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'Sai tên đăng nhập hoặc mật khẩu');
  }

  const token = signToken(user.id);
  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  const ms = parseDuration(env.jwt.expiresIn);
  const expiresAt = new Date(Date.now() + ms);

  await pool.query(
    'INSERT INTO sessions (user_id, token_hash, device_info, expires_at) VALUES (?, ?, ?, ?)',
    [user.id, tokenHash, deviceInfo || null, expiresAt]
  );

  return { token, user: toPublicUser(user) };
}

/** Thu hồi token hiện tại (logout). */
async function logout(token) {
  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  await pool.query('UPDATE sessions SET revoked = 1 WHERE token_hash = ?', [tokenHash]);
}

module.exports = { register, login, logout };
