const router = require('express').Router();

router.get('/health', (req, res) => res.json({ status: 'ok' }));
router.use('/auth', require('./auth.routes'));
router.use('/scans', require('./scan.routes'));

// TODO: router.use('/users', ...), '/categories', '/items', '/collection-points', '/leaderboard'

module.exports = router;
