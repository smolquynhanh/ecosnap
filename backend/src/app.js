const express = require('express');
const cors = require('cors');
const env = require('./config/env');
const routes = require('./routes');
const { notFound, errorHandler } = require('./middleware/errorHandler');

const app = express();

app.use(cors());
app.use(express.json({ limit: '1mb' }));

// Ảnh upload được phục vụ công khai (tên file là UUID khó đoán). Đủ cho đồ án.
app.use('/uploads', express.static(env.uploadDir));

app.use('/api/v1', routes);

app.use(notFound);
app.use(errorHandler);

module.exports = app;
