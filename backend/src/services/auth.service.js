const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const pool = require('../config/db');
const env = require('../config/env');
const HttpError = require('../utils/httpError');

function signToken(userId) {
  return jwt.sign({ sub: userId }, env.jwt.secret, { expiresIn: env.jwt.expiresIn });
}

// Không bao giờ trả password_hash ra ngoài.
function toPublicUser(row) {
  return {
    id: row.id,
    username: row.username,
    email: row.email,
    full_name: row.full_name,
    total_points: row.total_points,
  };
}

async function register({ username, email, password, fullName }) {
  const [dup] = await pool.query(
    'SELECT id FROM users WHERE username = ? OR email = ? LIMIT 1',
    [username, email]
  );
  if (dup.length) {
    throw new HttpError(409, 'USER_EXISTS', 'Tên đăng nhập hoặc email đã tồn tại');
  }

  const passwordHash = await bcrypt.hash(password, 10);

  let insertId;
  try {
    const [result] = await pool.query(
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

  const [rows] = await pool.query('SELECT * FROM users WHERE id = ?', [insertId]);
  return { user: toPublicUser(rows[0]), token: signToken(insertId) };
}

async function login({ username, password }) {
  const [rows] = await pool.query('SELECT * FROM users WHERE username = ? LIMIT 1', [username]);
  const user = rows[0];

  // Cùng một thông báo cho "sai tên" và "sai mật khẩu" để không lộ tài khoản nào tồn tại.
  const ok = user && (await bcrypt.compare(password, user.password_hash));
  if (!ok) {
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'Sai tên đăng nhập hoặc mật khẩu');
  }

  return { token: signToken(user.id), user: toPublicUser(user) };
}

module.exports = { register, login };
