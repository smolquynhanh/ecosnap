const jwt = require('jsonwebtoken');
const env = require('../config/env');
const HttpError = require('../utils/httpError');

// Yêu cầu header: Authorization: Bearer <token>
module.exports = (req, res, next) => {
  const header = req.headers.authorization || '';
  const [scheme, token] = header.split(' ');

  if (scheme !== 'Bearer' || !token) {
    return next(new HttpError(401, 'UNAUTHORIZED', 'Thiếu hoặc sai token đăng nhập'));
  }

  try {
    const payload = jwt.verify(token, env.jwt.secret);
    req.user = { id: payload.sub };
    next();
  } catch (err) {
    next(new HttpError(401, 'UNAUTHORIZED', 'Token không hợp lệ hoặc đã hết hạn'));
  }
};
