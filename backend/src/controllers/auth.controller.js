const asyncHandler = require('../utils/asyncHandler');
const HttpError = require('../utils/httpError');
const authService = require('../services/auth.service');

const USERNAME_RE = /^[a-zA-Z0-9_]{3,50}$/;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const str = (v) => (typeof v === 'string' ? v.trim() : '');

exports.register = asyncHandler(async (req, res) => {
  const body = req.body || {};
  const username = str(body.username);
  const email = str(body.email).toLowerCase();
  const password = typeof body.password === 'string' ? body.password : '';
  const fullName = str(body.full_name) || null;

  if (!USERNAME_RE.test(username)) {
    throw new HttpError(400, 'INVALID_USERNAME', 'Tên đăng nhập gồm 3–50 ký tự: chữ, số hoặc dấu _');
  }
  if (!EMAIL_RE.test(email) || email.length > 100) {
    throw new HttpError(400, 'INVALID_EMAIL', 'Email không hợp lệ');
  }
  if (password.length < 6 || password.length > 100) {
    throw new HttpError(400, 'INVALID_PASSWORD', 'Mật khẩu phải từ 6 đến 100 ký tự');
  }
  if (fullName && fullName.length > 100) {
    throw new HttpError(400, 'INVALID_FULL_NAME', 'Họ tên tối đa 100 ký tự');
  }

  const result = await authService.register({ username, email, password, fullName });
  res.status(201).json(result);
});

exports.login = asyncHandler(async (req, res) => {
  const body = req.body || {};
  const username = str(body.username);
  const password = typeof body.password === 'string' ? body.password : '';

  if (!username || !password) {
    throw new HttpError(400, 'MISSING_FIELDS', 'Vui lòng nhập tên đăng nhập và mật khẩu');
  }

  const result = await authService.login({ username, password });
  res.json(result);
});
