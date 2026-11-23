const router = require('express').Router();
const auth = require('../middleware/auth');
const upload = require('../middleware/upload');
const controller = require('../controllers/scan.controller');

// Thứ tự quan trọng: xác thực trước, rồi mới nhận file upload.
router.post('/', auth, upload.single('image'), controller.create);

// TODO: GET /           (lịch sử, phân trang)
// TODO: GET /:id        (chi tiết)
// TODO: DELETE /:id     (xóa + trừ điểm)
// TODO: GET /stats      (thống kê cho biểu đồ)

module.exports = router;
