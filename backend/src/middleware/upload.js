const multer = require('multer');
const env = require('../config/env');
const HttpError = require('../utils/httpError');

const ALLOWED = ['image/jpeg', 'image/png'];

// Giữ file trong bộ nhớ, rồi storage.service quyết định lưu ở đâu (đĩa, cloud...).
module.exports = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: env.scan.maxImageMb * 1024 * 1024, files: 1 },
  fileFilter: (req, file, cb) => {
    if (ALLOWED.includes(file.mimetype)) return cb(null, true);
    cb(new HttpError(400, 'INVALID_FILE_TYPE', 'Chỉ chấp nhận ảnh JPEG hoặc PNG'));
  },
});
