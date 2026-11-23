// Express 4 không tự bắt lỗi trong hàm async, nên bọc lại để chuyển lỗi sang errorHandler.
module.exports = (fn) => (req, res, next) =>
  Promise.resolve(fn(req, res, next)).catch(next);
