const jwt = require('jsonwebtoken');
const crypto = require('crypto');
const pool = require('../config/db');
const env = require('../config/env');
const HttpError = require('../utils/httpError');

// Yêu cầu header: Authorization: Bearer <token>
module.exports = async (req, res, next) => {
  const header = req.headers.authorization || '';
  const [scheme, token] = header.split(' ');

  if (scheme !== 'Bearer' || !token) {
    return next(new HttpError(401, 'UNAUTHORIZED', 'Thiếu hoặc sai token đăng nhập'));
  }

  let payload;
  try {
    payload = jwt.verify(token, env.jwt.secret);
  } catch {
    return next(new HttpError(401, 'UNAUTHORIZED', 'Token không hợp lệ hoặc đã hết hạn'));
  }

  // Kiểm tra session trong DB: đảm bảo token chưa bị thu hồi (logout).
  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  const [rows] = await pool.query(
    'SELECT id FROM sessions WHERE token_hash = ? AND revoked = 0 AND expires_at > NOW() LIMIT 1',
    [tokenHash]
  );
  if (!rows.length) {
    return next(new HttpError(401, 'UNAUTHORIZED', 'Phiên đăng nhập đã hết hạn hoặc đã đăng xuất'));
  }

  req.user = { id: payload.sub };
  next();
};
