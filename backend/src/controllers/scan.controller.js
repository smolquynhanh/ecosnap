const asyncHandler = require('../utils/asyncHandler');
const HttpError = require('../utils/httpError');
const scanService = require('../services/scan.service');

// POST /scans  (multipart/form-data: image, category_code, confidence)
exports.create = asyncHandler(async (req, res) => {
  if (!req.file) {
    throw new HttpError(400, 'IMAGE_REQUIRED', 'Thiếu file ảnh (field "image")');
  }

  const body = req.body || {};
  const categoryCode = typeof body.category_code === 'string' ? body.category_code.trim() : '';
  const confidence = Number(body.confidence);

  if (!categoryCode) {
    throw new HttpError(400, 'MISSING_CATEGORY', 'Thiếu category_code');
  }
  if (body.confidence === undefined || !Number.isFinite(confidence) || confidence < 0 || confidence > 1) {
    throw new HttpError(400, 'INVALID_CONFIDENCE', 'confidence phải là số từ 0 đến 1');
  }

  const result = await scanService.createScan({
    userId: req.user.id,
    categoryCode,
    confidence,
    file: req.file,
  });
  res.status(201).json(result);
});
