const router = require('express').Router();
const controller = require('../controllers/auth.controller');
const auth = require('../middleware/auth');

router.post('/register', controller.register);
router.post('/login',    controller.login);
router.post('/logout',   auth, controller.logout);  // Auth: Có – thu hồi session hiện tại

module.exports = router;
