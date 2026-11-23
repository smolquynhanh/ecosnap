const path = require('path');
require('dotenv').config({ path: path.resolve(__dirname, '../../.env') });

const required = ['DB_HOST', 'DB_USER', 'DB_NAME', 'JWT_SECRET'];
const missing = required.filter((k) => !process.env[k]);
if (missing.length) {
  throw new Error(`Thiếu biến môi trường trong .env: ${missing.join(', ')}`);
}

module.exports = {
  port: Number(process.env.PORT) || 3000,
  publicBaseUrl: (process.env.PUBLIC_BASE_URL || 'http://localhost:3000').replace(/\/+$/, ''),
  uploadDir: path.resolve(__dirname, '../../uploads'),
  db: {
    host: process.env.DB_HOST,
    port: Number(process.env.DB_PORT) || 3306,
    user: process.env.DB_USER,
    password: process.env.DB_PASSWORD || '',
    database: process.env.DB_NAME,
  },
  jwt: {
    secret: process.env.JWT_SECRET,
    expiresIn: process.env.JWT_EXPIRES_IN || '7d',
  },
  // Quy tắc nghiệp vụ cho điểm xanh (xem mục 6 trong docs/api.md) – đổi tại đây.
  scan: {
    minConfidence: 0.7,   // chỉ cộng điểm khi độ tin cậy >= ngưỡng này
    pointsPerScan: 10,    // điểm cộng mỗi lần quét hợp lệ
    dailyScanLimit: 5,    // số lần quét được cộng điểm tối đa mỗi ngày
    maxImageMb: 5,        // dung lượng ảnh tối đa
  },
};
