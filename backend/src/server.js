const app = require('./app');
const env = require('./config/env');

// 0.0.0.0 để điện thoại cùng mạng (Wi-Fi/hotspot) truy cập được qua IP máy tính.
app.listen(env.port, '0.0.0.0', () => {
  console.log(`EcoSnap API chạy tại http://localhost:${env.port}/api/v1`);
});
