// Lỗi có mã HTTP + mã lỗi nghiệp vụ, errorHandler sẽ chuyển thành JSON thống nhất.
class HttpError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

module.exports = HttpError;
