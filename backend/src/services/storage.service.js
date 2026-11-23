// Lớp lưu trữ ảnh. Hiện lưu ra đĩa; sau này đổi sang cloud storage chỉ cần sửa file này
// (giữ nguyên 3 hàm saveScanImage / remove / urlFor).
const fs = require('fs/promises');
const path = require('path');
const crypto = require('crypto');
const env = require('../config/env');

const EXT = { 'image/jpeg': '.jpg', 'image/png': '.png' };

// Trả về đường dẫn tương đối (key), ví dụ "scans/3f2a....jpg" – đây là giá trị lưu trong DB.
async function saveScanImage(buffer, mimetype) {
  const dir = path.join(env.uploadDir, 'scans');
  await fs.mkdir(dir, { recursive: true });
  const filename = crypto.randomUUID() + (EXT[mimetype] || '.jpg');
  await fs.writeFile(path.join(dir, filename), buffer);
  return `scans/${filename}`;
}

async function remove(key) {
  if (!key) return;
  await fs.unlink(path.join(env.uploadDir, key)).catch(() => {});
}

// Tạo URL đầy đủ lúc trả response, nên đổi PUBLIC_BASE_URL (ngrok...) không làm hỏng dữ liệu cũ.
function urlFor(key) {
  return key ? `${env.publicBaseUrl}/uploads/${key}` : null;
}

module.exports = { saveScanImage, remove, urlFor };
