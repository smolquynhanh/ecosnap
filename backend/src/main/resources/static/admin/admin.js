'use strict';

/* Trang quản trị EcoSnap. JavaScript thuần, không cần build; gọi REST API /api/v1 cùng domain.
   Mọi dữ liệu được chèn qua textContent (hàm h) nên nội dung người dùng nhập không thể chạy script. */

const API = '/api/v1';
const TOKEN_KEY = 'ecosnap_admin_token';
const $ = (id) => document.getElementById(id);

let me = null;
let renderSeq = 0;

// ---------- Giao diện ----------

/* Cùng quy tắc với SeasonalThemeManager của app: "auto" bật Giáng sinh từ 01/12 đến hết 31/12. */
const THEME_KEY = 'ecosnap_admin_theme';

function applyTheme(mode) {
  const christmas = mode === 'christmas' || (mode === 'auto' && new Date().getMonth() === 11);
  const theme = christmas ? 'christmas' : 'default';
  document.documentElement.dataset.theme = theme;
  // Hai theme dùng chung tên file (thư mục assets/ ở gốc repo), nên đổi theme chỉ là đổi thư mục
  for (const img of document.querySelectorAll('img[data-asset]')) img.src = `assets/${theme}/${img.dataset.asset}`;
  $('favicon').href = `assets/${theme}/app-icon.svg`;
  $('snow').hidden = !christmas;
}

/** Tuyết ở trang đăng nhập. Chỉ vẽ khi canvas đang hiện; máy tắt hiệu ứng chuyển động thì tuyết đứng yên. */
function startSnow() {
  const canvas = $('snow');
  const ctx = canvas.getContext('2d');
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  const flakes = Array.from({ length: 110 }, () => {
    const depth = Math.random() ** 2; // Phần lớn ở xa: nhỏ, mờ, rơi chậm
    return { x: Math.random(), y: Math.random(), r: 1 + depth * 3.2, speed: 18 + depth * 42, sway: 6 + depth * 16, phase: Math.random() * 6.28, alpha: 0.35 + depth * 0.55 };
  });
  let last = 0;
  const frame = (now) => {
    requestAnimationFrame(frame);
    const { clientWidth: w, clientHeight: height } = canvas;
    if (!w) return;
    const scale = devicePixelRatio || 1;
    if (canvas.width !== Math.round(w * scale) || canvas.height !== Math.round(height * scale)) {
      canvas.width = Math.round(w * scale);
      canvas.height = Math.round(height * scale);
    }
    const dt = still.matches ? 0 : Math.min((now - last) / 1000, 0.05);
    last = now;
    ctx.setTransform(scale, 0, 0, scale, 0, 0);
    ctx.clearRect(0, 0, w, height);
    ctx.fillStyle = '#fff';
    for (const f of flakes) {
      f.y += (f.speed * dt) / height;
      f.phase += dt * 0.8;
      if (f.y > 1.02) Object.assign(f, { y: -0.02, x: Math.random() });
      ctx.globalAlpha = f.alpha;
      ctx.beginPath();
      ctx.arc(f.x * w + Math.sin(f.phase) * f.sway, f.y * height, f.r, 0, 6.2832);
      ctx.fill();
    }
  };
  requestAnimationFrame(frame);
}

function savedTheme() {
  try {
    const mode = localStorage.getItem(THEME_KEY);
    return ['christmas', 'default'].includes(mode) ? mode : 'auto';
  } catch {
    return 'auto'; // Trình duyệt chặn lưu trữ
  }
}

$('theme').value = savedTheme();
applyTheme($('theme').value);
startSnow();
$('theme').addEventListener('change', (e) => {
  applyTheme(e.target.value);
  try {
    localStorage.setItem(THEME_KEY, e.target.value);
  } catch { /* Vẫn đổi giao diện cho lần mở này */ }
});

// ---------- Tiện ích ----------

function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [key, value] of Object.entries(props || {})) {
    if (value == null || value === false) continue;
    if (key === 'class') el.className = value;
    else if (key === 'style') Object.assign(el.style, value);
    else if (key.startsWith('on')) el.addEventListener(key.slice(2), value);
    else if (key in el && key !== 'list') el[key] = value;
    else el.setAttribute(key, value === true ? '' : value);
  }
  el.append(...children.flat().filter((c) => c != null && c !== false));
  return el;
}

const num = (n) => (n == null ? '—' : Number(n).toLocaleString('vi-VN'));
const pct = (r) => (r == null ? '—' : (r * 100).toLocaleString('vi-VN', { maximumFractionDigits: 1 }) + '%');

/** Server trả giờ Việt Nam không kèm múi giờ nên định dạng thẳng từ chuỗi. */
function time(iso) {
  if (!iso) return '—';
  const [d, t = ''] = iso.split('T');
  const [y, m, day] = d.split('-');
  return `${day}/${m}/${y} ${t.slice(0, 5)}`.trim();
}

/** Ảnh trên cùng server dùng đường dẫn tương đối; ảnh ngoài chỉ nhận https. */
function imageSrc(url) {
  if (!url) return null;
  try {
    const u = new URL(url, location.origin);
    if (/^\/(uploads|static)\//.test(u.pathname)) return u.pathname;
    return u.protocol === 'https:' ? u.href : null;
  } catch {
    return null;
  }
}

class ApiError extends Error {}

async function api(path, { method = 'GET', body, raw = false } = {}) {
  const headers = {};
  const token = sessionStorage.getItem(TOKEN_KEY);
  if (token) headers.Authorization = `Bearer ${token}`;
  const isForm = body instanceof FormData;
  if (body && !isForm) headers['Content-Type'] = 'application/json';

  let res;
  try {
    res = await fetch(API + path, { method, headers, body: isForm ? body : body && JSON.stringify(body) });
  } catch {
    throw new ApiError('Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.');
  }
  if (res.status === 401 && token) {
    showLogin('Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.');
    throw new ApiError('Phiên đăng nhập đã hết hạn.');
  }
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new ApiError(detail?.error?.message || `Máy chủ báo lỗi ${res.status}.`);
  }
  if (raw) return res;
  return res.status === 204 ? null : res.json();
}

let toastTimer;
function toast(message, bad = false) {
  const el = $('toast');
  // Hộp thoại modal nằm ở top layer nên thông báo phải vào trong mới nhìn thấy
  (document.querySelector('dialog[open]') || document.body).append(el);
  el.textContent = message;
  el.classList.toggle('bad', bad);
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, bad ? 7000 : 4000);
}

/** Khóa nút trong lúc chờ server để không gửi trùng. */
function button(label, onClick, cls = '') {
  return h('button', {
    type: 'button',
    class: `btn ${cls}`,
    onclick: async (e) => {
      const btn = e.currentTarget;
      btn.disabled = true;
      try {
        await onClick();
      } catch (err) {
        toast(err.message, true);
      } finally {
        btn.disabled = false;
      }
    },
  }, label);
}

const tag = (text, kind = '') => h('span', { class: `tag ${kind}` }, text);
const activeTag = (on, yes = 'Hoạt động', no = 'Tạm ngưng') => tag(on ? yes : no, on ? '' : 'off');
const empty = (text) => h('div', { class: 'panel empty' }, text);

function thumb(url) {
  const src = imageSrc(url);
  return src ? h('img', { class: 'thumb', src, alt: '', loading: 'lazy' }) : h('span', { class: 'thumb' });
}

/** columns: [nhãn, hàm tạo ô, class, { sorted, control }]. `control` thay cho nhãn: nút sắp xếp hoặc ô lọc.
    Bảng có ô lọc vẫn giữ tiêu đề khi không có dòng nào, để còn chỗ bỏ lọc. */
function table(columns, rows, emptyText, footer) {
  if (!rows.length && !columns.some((c) => c[3])) return empty(emptyText);
  return h('div', { class: 'panel' },
    h('div', { class: 'scroll' }, h('table', {},
      h('thead', {}, h('tr', {}, columns.map(([label, , cls, head]) =>
        h('th', { class: cls, scope: 'col', 'aria-sort': head?.sorted }, head?.control || label)))),
      h('tbody', {}, !rows.length && h('tr', {}, h('td', { class: 'empty', colSpan: columns.length }, emptyText)), rows.map((r) => h('tr', {}, columns.map(([, cell, cls]) => h('td', { class: cls }, cell(r)))))))),
    footer);
}

function pager({ page, limit, total }, go) {
  const pages = Math.max(1, Math.ceil(total / limit));
  return h('div', { class: 'pager' },
    h('span', { class: 'muted small' }, `${num(total)} dòng, trang ${page}/${pages}`),
    h('div', { class: 'row' },
      h('button', { type: 'button', class: 'btn sm', disabled: page <= 1, onclick: () => go(page - 1) }, 'Trước'),
      h('button', { type: 'button', class: 'btn sm', disabled: page >= pages, onclick: () => go(page + 1) }, 'Sau')));
}

function tabs(options, current, pick) {
  return h('div', { class: 'tabs', role: 'group' }, options.map(([value, label]) =>
    h('button', { type: 'button', 'aria-pressed': String(value === current), onclick: () => pick(value) }, label)));
}

// ---------- Hộp thoại ----------

function openDialog(content, wide = false) {
  const dlg = h('dialog', { class: wide ? 'wide' : '' }, content);
  dlg.addEventListener('close', () => {
    document.body.append($('toast'));
    dlg.remove();
  });
  document.body.append(dlg);
  dlg.showModal();
  return dlg;
}

function confirmDialog(title, message, actionLabel, danger = true) {
  return new Promise((resolve) => {
    let ok = false;
    const dlg = openDialog(h('div', { class: 'dlg' },
      h('h2', {}, title),
      h('p', {}, message),
      h('div', { class: 'dlg-foot' },
        h('button', { type: 'button', class: 'btn', onclick: () => dlg.close() }, 'Hủy'),
        h('button', {
          type: 'button',
          class: `btn ${danger ? 'danger' : 'primary'}`,
          onclick: () => { ok = true; dlg.close(); },
        }, actionLabel))));
    dlg.addEventListener('close', () => resolve(ok));
  });
}

/** fields: { name, label, type, value, options, full, hint, when(values), ...thuộc tính input } */
function formDialog({ title, fields, submit, onSubmit }) {
  const error = h('p', { class: 'form-error', role: 'alert', hidden: true });
  const controls = {};
  const wrappers = fields.map((f) => {
    const { name, label, type = 'text', value, options, full, hint, when, ...attrs } = f;
    let input;
    if (type === 'select') {
      input = h('select', { name, ...attrs }, options.map(([v, text]) => h('option', { value: v }, text)));
      input.value = value ?? options[0]?.[0] ?? '';
    } else if (type === 'textarea') {
      input = h('textarea', { name, value: value ?? '', ...attrs });
    } else if (type === 'checkbox') {
      input = h('input', { name, type, checked: !!value });
    } else {
      input = h('input', { name, type, ...attrs });
      if (type !== 'file') input.value = value ?? '';
    }
    controls[name] = input;
    const el = type === 'checkbox'
      ? h('label', { class: 'check full' }, input, label)
      : h('label', { class: `field ${full ? 'full' : ''}` }, h('span', {}, label), input, hint && h('small', { class: 'muted' }, hint));
    return { el, when, input };
  });

  const read = () => Object.fromEntries(fields.map((f) => {
    const el = controls[f.name];
    if (f.type === 'checkbox') return [f.name, el.checked];
    if (f.type === 'file') return [f.name, el.files[0]];
    if (f.type === 'number') return [f.name, el.value === '' ? null : Number(el.value)];
    return [f.name, f.type === 'password' ? el.value : el.value.trim()];
  }));
  const sync = () => {
    const values = read();
    for (const w of wrappers) {
      if (!w.when) continue;
      const on = w.when(values);
      w.el.hidden = !on;
      w.input.disabled = !on;
    }
  };

  const save = h('button', { class: 'btn primary' }, submit);
  const form = h('form', {
    class: 'dlg',
    onchange: sync,
    onsubmit: async (e) => {
      e.preventDefault();
      error.hidden = true;
      save.disabled = true;
      try {
        const message = await onSubmit(read());
        dlg.close();
        toast(message || 'Đã lưu.');
        route();
      } catch (err) {
        error.textContent = err.message;
        error.hidden = false;
        error.scrollIntoView({ block: 'nearest' });
      } finally {
        save.disabled = false;
      }
    },
  },
  h('h2', {}, title),
  h('div', { class: 'grid2' }, wrappers.map((w) => w.el)),
  error,
  h('div', { class: 'dlg-foot' }, h('button', { type: 'button', class: 'btn', onclick: () => dlg.close() }, 'Hủy'), save));
  sync();
  const dlg = openDialog(form);
}

// ---------- Tổng quan ----------

async function overviewPage() {
  const s = await api('/admin/stats');
  setBadges(s);
  const stat = (label, value, note) =>
    h('div', { class: 'stat' }, h('span', { class: 'muted small' }, label), h('b', {}, num(value)), h('span', { class: 'muted small' }, note));

  const maxDay = Math.max(1, ...s.daily.map((d) => d.scans));
  const daily = h('div', { class: 'columns' }, s.daily.map((d) =>
    h('div', { title: `${num(d.scans)} lượt quét, ${num(d.points)} điểm` },
      h('span', {}, num(d.scans)),
      h('div', { class: 'track' }, h('div', { class: 'bar', style: { height: `${(d.scans / maxDay) * 100}%` } })),
      h('span', { class: 'muted' }, d.date.slice(8) + '/' + d.date.slice(5, 7)))));

  const maxClass = Math.max(1, ...s.by_class.map((c) => c.scans));
  const classes = h('div', { class: 'hbars' }, s.by_class.flatMap((c) => [
    h('span', {}, c.class_name),
    h('div', { class: 'track' }, h('div', { class: 'bar', style: { width: `${(c.scans / maxClass) * 100}%` } })),
    h('span', { class: 'num' }, num(c.scans)),
  ]));

  const m = s.model;
  const todo = [
    s.pending_feedbacks && h('a', { href: '#feedback' }, `${num(s.pending_feedbacks)} phản hồi AI chờ duyệt`),
    s.pending_points && h('a', { href: '#points' }, `${num(s.pending_points)} điểm thu gom chờ duyệt`),
  ].filter(Boolean);

  return [
    todo.length ? h('div', { class: 'todo' }, todo) : null,
    h('div', { class: 'stats' },
      stat('Người dùng', s.total_users, `${num(s.new_users_week)} mới trong 7 ngày`),
      stat('Lượt quét hôm nay', s.scans_today, `${num(s.scans_week)} trong 7 ngày`),
      stat('Điểm đã thưởng', s.points_awarded, 'từ lượt quét'),
      stat('Đơn đổi cây', s.redemptions_total, `${num(s.redemptions_redeemed)} đã giao cây`),
      stat('Điểm thu gom', s.approved_points, 'đang hiển thị trên bản đồ')),
    h('div', { class: 'two' },
      h('section', { class: 'panel pad' }, h('h2', {}, 'Lượt quét 7 ngày gần nhất'), daily),
      h('section', { class: 'panel pad' }, h('h2', {}, 'Lượt quét theo nhóm rác'), classes)),
    h('section', { class: 'panel pad' },
      h('h2', {}, 'Model AI đang chạy'),
      h('dl', { class: 'facts' },
        h('dt', {}, 'Phiên bản'), h('dd', {}, m.active_version || 'Chưa có'),
        h('dt', {}, 'Người dùng đồng ý với AI'), h('dd', {}, `${pct(m.agreement_rate)} (${num(m.scans)} lượt quét trong ${m.window_days} ngày)`),
        h('dt', {}, 'Mẫu đã duyệt, chưa train'), h('dd', {}, num(m.feedback_approved_untrained))),
      h('p', { class: 'muted small' },
        'Tỷ lệ này ước tính từ việc người dùng có đổi nhãn hay không, không phải độ chính xác đo trên tập kiểm thử.')),
  ];
}

// ---------- Người dùng ----------

const ROLE = { user: 'Người dùng', partner: 'Đối tác', admin: 'Quản trị' };
const STAFF = { manager: 'Quản lý', staff: 'Nhân viên' };
const usersState = { role: 'all', q: '', page: 1, sort: 'created_at', order: 'desc', active: '' };

/** Đổi bộ lọc, về trang 1 rồi trả con trỏ về đúng ô vừa bấm vì bảng được vẽ lại. */
async function filterUsers(changes, controlId) {
  Object.assign(usersState, changes, { page: 1 });
  await route();
  $(controlId)?.focus();
}

/** Tiêu đề cột sắp xếp được: bấm lần đầu là giảm dần, bấm lại thì đảo chiều. */
function sortHead(label, key) {
  const current = usersState.sort === key && usersState.order;
  const next = current === 'desc' ? 'asc' : 'desc';
  const id = `sort-${key}`;
  return {
    sorted: current ? `${current}ending` : 'none',
    control: h('button', {
      id, type: 'button', class: `sort ${current || ''}`,
      title: next === 'asc' ? 'Sắp xếp tăng dần' : 'Sắp xếp giảm dần',
      onclick: () => filterUsers({ sort: key, order: next }, id),
    }, label),
  };
}

function statusHead() {
  const select = h('select', {
    id: 'filter-active', 'aria-label': 'Lọc theo trạng thái',
    onchange: () => filterUsers({ active: select.value }, 'filter-active'),
  }, [['', 'Tất cả'], ['true', 'Hoạt động'], ['false', 'Đã khóa']].map(([value, label]) =>
    h('option', { value, selected: value === usersState.active }, label)));
  return { control: h('span', { class: 'head-filter' }, 'Trạng thái', select) };
}

async function usersPage() {
  const query = new URLSearchParams({ role: usersState.role, q: usersState.q, page: usersState.page, limit: 20, sort: usersState.sort, order: usersState.order });
  if (usersState.active) query.set('is_active', usersState.active);
  const res = await api(`/admin/users?${query}`);
  const search = h('input', { type: 'search', value: usersState.q, placeholder: 'Tên, email…', 'aria-label': 'Tìm người dùng' });

  return [
    h('div', { class: 'toolbar' },
      h('form', {
        class: 'row',
        onsubmit: (e) => { e.preventDefault(); Object.assign(usersState, { q: search.value.trim(), page: 1 }); route(); },
      }, search, h('button', { class: 'btn' }, 'Tìm')),
      tabs([['all', 'Tất cả'], ...Object.entries(ROLE)], usersState.role, (role) => { Object.assign(usersState, { role, page: 1 }); route(); })),
    table([
      ['Tài khoản', (u) => [h('strong', {}, u.full_name || u.username), h('span', { class: 'sub' }, u.email)]],
      ['Vai trò', (u) => [ROLE[u.role], u.partner_name && h('span', { class: 'sub' }, `${STAFF[u.staff_role] || ''}, ${u.partner_name}`)]],
      ['Điểm', (u) => num(u.total_points), 'num', sortHead('Điểm', 'points')],
      ['Ngày tạo', (u) => time(u.created_at), '', sortHead('Ngày tạo', 'created_at')],
      ['Trạng thái', (u) => activeTag(u.is_active, 'Hoạt động', 'Đã khóa'), '', statusHead()],
      ['', (u) => (u.id === me.id
        ? h('div', { class: 'cell-actions muted small' }, 'Tài khoản của bạn')
        : h('div', { class: 'cell-actions' },
          button('Sửa', () => editUser(u), 'sm'),
          button(u.is_active ? 'Khóa' : 'Mở khóa', () => toggleUser(u), u.is_active ? 'sm danger' : 'sm')))],
    ], res.data, 'Không có tài khoản nào khớp bộ lọc.', pager(res, (p) => { usersState.page = p; route(); })),
  ];
}

async function toggleUser(u) {
  if (u.is_active && !await confirmDialog('Khóa tài khoản?', `${u.email} sẽ bị đăng xuất khỏi mọi thiết bị và không đăng nhập được cho tới khi mở khóa.`, 'Khóa tài khoản')) return;
  await api(`/admin/users/${u.id}/status`, { method: 'PATCH', body: { is_active: !u.is_active } });
  toast(u.is_active ? 'Đã khóa tài khoản.' : 'Đã mở khóa tài khoản.');
  route();
}

async function editUser(u) {
  const partners = await api('/admin/partners');
  formDialog({
    title: `Sửa ${u.full_name || u.username}`,
    submit: 'Lưu thay đổi',
    fields: [
      { name: 'role', label: 'Vai trò', type: 'select', value: u.role, options: Object.entries(ROLE), full: true, hint: 'Đổi vai trò sẽ đăng xuất tài khoản này khỏi mọi thiết bị.' },
      { name: 'partner_id', label: 'Cửa hàng', type: 'select', value: u.partner_id ?? undefined, required: true, options: partners.map((p) => [String(p.id), p.name]), when: (v) => v.role === 'partner' },
      { name: 'staff_role', label: 'Chức vụ', type: 'select', value: u.staff_role || 'staff', options: Object.entries(STAFF), when: (v) => v.role === 'partner' },
      { name: 'points', label: 'Điểm hiện có', type: 'number', min: 0, step: 1, value: u.total_points ?? 0, required: true, full: true, hint: 'Chênh lệch được ghi vào sổ cái điểm.', when: (v) => v.role === 'user' },
    ],
    onSubmit: async (v) => {
      const body = {};
      const staffChanged = v.role === 'partner' && (Number(v.partner_id) !== u.partner_id || v.staff_role !== u.staff_role);
      if (v.role !== u.role || staffChanged) body.role = v.role;
      if (v.role === 'partner' && body.role) Object.assign(body, { partner_id: Number(v.partner_id), staff_role: v.staff_role });
      if (v.role === 'user' && v.points !== (u.total_points ?? 0)) body.points = v.points;
      if (!Object.keys(body).length) return 'Không có gì thay đổi.';
      return (await api(`/admin/users/${u.id}`, { method: 'PUT', body })).message;
    },
  });
}

// ---------- Cửa hàng đối tác ----------

const managerFields = (when, required = true) => [
  { name: 'manager_full_name', label: 'Họ tên quản lý', maxLength: 100, when },
  { name: 'manager_username', label: 'Tên đăng nhập', required, maxLength: 50, when },
  { name: 'manager_email', label: 'Email', type: 'email', required, maxLength: 100, when },
  { name: 'manager_password', label: 'Mật khẩu ban đầu', type: 'password', required, minLength: 6, maxLength: 100, autocomplete: 'new-password', when },
];

async function partnersPage(actions) {
  const rows = await api('/admin/partners');
  actions.push(button('Thêm cửa hàng', createPartner, 'primary'));
  return [table([
    ['Cửa hàng', (p) => [h('strong', {}, p.name), h('span', { class: 'sub' }, p.address)]],
    ['Mã', (p) => p.code],
    ['Điện thoại', (p) => p.phone || '—'],
    ['Nhân sự', (p) => num(p.staff_count), 'num'],
    ['Cây còn', (p) => num(p.available_plants), 'num'],
    ['Trạng thái', (p) => activeTag(p.is_active)],
    ['', (p) => h('div', { class: 'cell-actions' },
      button('Kho cây', () => showInventory(p), 'sm'),
      button('Sửa', () => editPartner(p), 'sm'),
      button('Xóa', () => deletePartner(p), 'sm danger'))],
  ], rows, 'Chưa có cửa hàng đối tác nào.')];
}

function createPartner() {
  formDialog({
    title: 'Thêm cửa hàng đối tác',
    submit: 'Thêm cửa hàng',
    fields: [
      { name: 'name', label: 'Tên cửa hàng', required: true, maxLength: 150 },
      { name: 'code', label: 'Mã cửa hàng', required: true, pattern: '[A-Za-z0-9_]{3,30}', title: '3–30 ký tự chữ, số hoặc _', placeholder: 'VUON_XANH_Q1' },
      { name: 'address', label: 'Địa chỉ', required: true, maxLength: 255, full: true },
      { name: 'latitude', label: 'Vĩ độ', type: 'number', step: 'any', min: -90, max: 90, required: true, placeholder: '10.7992' },
      { name: 'longitude', label: 'Kinh độ', type: 'number', step: 'any', min: -180, max: 180, required: true, placeholder: '106.7445' },
      { name: 'opens_at', label: 'Giờ mở cửa', type: 'time', value: '08:00', required: true },
      { name: 'closes_at', label: 'Giờ đóng cửa', type: 'time', value: '20:00', required: true },
      { name: 'phone', label: 'Điện thoại', type: 'tel', maxLength: 20 },
      { name: 'with_manager', label: 'Tạo luôn tài khoản quản lý cửa hàng (gửi thông tin qua email)', type: 'checkbox' },
      ...managerFields((v) => v.with_manager),
    ],
    onSubmit: async ({ with_manager: withManager, ...v }) => {
      if (!withManager) for (const f of managerFields()) delete v[f.name];
      await api('/admin/partners', { method: 'POST', body: v });
      return 'Đã thêm cửa hàng.';
    },
  });
}

function editPartner(p) {
  formDialog({
    title: `Sửa ${p.name}`,
    submit: 'Lưu thay đổi',
    fields: [
      { name: 'name', label: 'Tên cửa hàng', value: p.name, required: true, maxLength: 150, full: true },
      { name: 'address', label: 'Địa chỉ', value: p.address, required: true, maxLength: 255, full: true },
      { name: 'phone', label: 'Điện thoại', type: 'tel', value: p.phone, maxLength: 20 },
      { name: 'is_active', label: 'Đang hoạt động', type: 'checkbox', value: p.is_active },
      { name: 'with_manager', label: 'Cấp thêm tài khoản quản lý (gửi thông tin qua email)', type: 'checkbox' },
      ...managerFields((v) => v.with_manager),
    ],
    onSubmit: async ({ with_manager: withManager, is_active: isActive, ...v }) => {
      if (!withManager) for (const f of managerFields()) delete v[f.name];
      // Bật/tắt đi qua endpoint riêng vì chỉ endpoint đó ghi audit_logs
      const res = await api(`/admin/partners/${p.id}`, { method: 'PUT', body: v });
      if (isActive !== p.is_active) await api(`/admin/partners/${p.id}/status`, { method: 'PATCH', body: { is_active: isActive } });
      return res.message;
    },
  });
}

async function deletePartner(p) {
  if (!await confirmDialog('Xóa cửa hàng?', `${p.name} cùng kho cây và liên kết nhân sự sẽ bị xóa. Nếu cửa hàng đã từng giao cây, hệ thống chỉ chuyển sang tạm ngưng để giữ lịch sử.`, 'Xóa cửa hàng')) return;
  toast((await api(`/admin/partners/${p.id}`, { method: 'DELETE' })).message);
  route();
}

async function showInventory(p) {
  const rows = await api(`/admin/partners/${p.id}/inventory`);
  const dlg = openDialog(h('div', { class: 'dlg' },
    h('h2', {}, `Kho cây ${p.name}`),
    table([
      ['Loại cây', (r) => r.plant_name],
      ['Còn', (r) => num(r.available), 'num'],
      ['Đã giao', (r) => num(r.redeemed), 'num'],
      ['Hỏng', (r) => num(r.damaged), 'num'],
    ], rows, 'Cửa hàng chưa nhập cây nào.'),
    h('div', { class: 'dlg-foot' }, h('button', { type: 'button', class: 'btn', onclick: () => dlg.close() }, 'Đóng'))), true);
}

// ---------- Cây xanh ----------

async function plantsPage(actions) {
  const all = await api('/admin/plants');
  const waiting = all.filter((p) => p.approval_status === 'pending');
  const rows = all.filter((p) => p.approval_status !== 'pending');
  actions.push(button('Thêm cây', createPlant, 'primary'));
  const name = (p) => h('div', { class: 'with-thumb' }, thumb(p.image_url), h('div', {}, h('strong', {}, p.name), h('span', { class: 'sub' }, p.description)));

  return [
    waiting.length ? h('h2', {}, 'Cửa hàng đề xuất, chờ duyệt') : null,
    waiting.length ? table([
      ['Cây', name],
      ['Cửa hàng', (p) => p.proposed_by_partner_name || '—'],
      ['Điểm đổi', (p) => num(p.points_required), 'num'],
      ['', (p) => h('div', { class: 'cell-actions' },
        button('Duyệt', async () => { toast((await api(`/admin/plants/${p.id}/approve`, { method: 'POST' })).message); route(); }, 'sm primary'),
        button('Từ chối', () => rejectPlant(p), 'sm danger'))],
    ], waiting, '') : null,
    waiting.length ? h('h2', {}, 'Danh mục đổi thưởng') : null,
    table([
      ['Cây', name],
      ['Điểm đổi', (p) => num(p.points_required), 'num'],
      ['Tồn kho', (p) => num(p.total_available_stock), 'num'],
      ['Đã giao', (p) => num(p.redeemed_count), 'num'],
      ['Trạng thái', (p) => activeTag(p.is_active, 'Đang hiển thị', 'Đã ẩn')],
      ['', (p) => h('div', { class: 'cell-actions' },
        button('Sửa', () => editPlant(p), 'sm'),
        button(p.is_active ? 'Ẩn' : 'Hiện', async () => {
          await api(`/admin/plants/${p.id}`, { method: 'PATCH', body: { is_active: !p.is_active } });
          toast(p.is_active ? `Đã ẩn ${p.name}.` : `Đã hiện ${p.name}.`);
          route();
        }, 'sm'))],
    ], rows, 'Danh mục chưa có cây nào.'),
  ];
}

const plantFields = (p = {}) => [
  { name: 'name', label: 'Tên cây', value: p.name, required: true, maxLength: 100 },
  { name: 'points', label: 'Điểm đổi', type: 'number', min: 1, step: 1, value: p.points_required, required: true },
  { name: 'description', label: 'Đặc điểm', type: 'textarea', value: p.description, full: true },
  { name: 'care', label: 'Cách chăm sóc', type: 'textarea', value: p.care_guide, full: true },
  { name: 'image_url', label: 'Đường dẫn ảnh', value: p.image_url, maxLength: 500, full: true, placeholder: 'https://… hoặc /static/plants/sen_da.png' },
];

function createPlant() {
  formDialog({
    title: 'Thêm cây',
    submit: 'Thêm cây',
    fields: [
      ...plantFields(),
      { name: 'code', label: 'Mã cây', required: true, pattern: '[a-zA-Z0-9_]{2,50}', title: '2–50 ký tự chữ, số hoặc _', placeholder: 'sen_da_nau', full: true },
    ],
    onSubmit: async (v) => {
      const plant = await api('/admin/plants', { method: 'POST', body: { code: v.code, name: v.name, description: v.description, care_guide: v.care, points_required: v.points } });
      if (v.image_url) await api(`/admin/plants/${plant.id}`, { method: 'PUT', body: { image_url: v.image_url } });
      return `Đã thêm ${v.name}.`;
    },
  });
}

function editPlant(p) {
  formDialog({
    title: `Sửa ${p.name}`,
    submit: 'Lưu thay đổi',
    fields: plantFields(p),
    onSubmit: async (v) => (await api(`/admin/plants/${p.id}`, {
      method: 'PUT',
      body: { name: v.name, points_cost: v.points, characteristics: v.description, care: v.care, image_url: v.image_url },
    })).message,
  });
}

function rejectPlant(p) {
  formDialog({
    title: `Từ chối ${p.name}`,
    submit: 'Từ chối đề xuất',
    fields: [{ name: 'note', label: 'Lý do (không bắt buộc)', type: 'textarea', maxLength: 500, full: true }],
    onSubmit: async (v) => (await api(`/admin/plants/${p.id}/reject`, { method: 'POST', body: { note: v.note || null } })).message,
  });
}

// ---------- Điểm thu gom ----------

const REVIEW = { pending: 'Chờ duyệt', approved: 'Đã duyệt', rejected: 'Từ chối' };
const reviewTag = (s) => tag(REVIEW[s] || s, { pending: 'wait', rejected: 'off' }[s]);
let pointStatus = 'pending';

async function pointsPage() {
  const rows = await api(`/admin/collection-points?status=${pointStatus}`);
  const review = (p, status) => async () => {
    await api(`/admin/collection-points/${p.id}/review`, { method: 'PATCH', body: { status } });
    toast(status === 'approved' ? `Đã duyệt ${p.name}.` : `Đã từ chối ${p.name}.`);
    route();
  };
  return [
    tabs([...Object.entries(REVIEW), ['all', 'Tất cả']], pointStatus, (s) => { pointStatus = s; route(); }),
    table([
      ['Địa điểm', (p) => [h('strong', {}, p.name), h('span', { class: 'sub' }, p.address || 'Chưa có địa chỉ'),
        h('a', { class: 'small', target: '_blank', rel: 'noopener', href: `https://www.openstreetmap.org/?mlat=${p.latitude}&mlon=${p.longitude}#map=17/${p.latitude}/${p.longitude}` }, 'Xem trên bản đồ')]],
      ['Nhận loại rác', (p) => p.categories.map((c) => c.name).join(', ') || '—'],
      ['Giờ mở cửa', (p) => p.open_hours || '—'],
      ['Người đề xuất', (p) => p.suggested_by_username || '—'],
      ['Trạng thái', (p) => reviewTag(p.status)],
      ['', (p) => h('div', { class: 'cell-actions' },
        p.status === 'pending' && button('Duyệt', review(p, 'approved'), 'sm primary'),
        p.status === 'pending' && button('Từ chối', review(p, 'rejected'), 'sm'),
        button('Xóa', async () => {
          if (!await confirmDialog('Xóa điểm thu gom?', `${p.name} sẽ biến mất khỏi bản đồ trong app và không khôi phục được.`, 'Xóa điểm thu gom')) return;
          toast((await api(`/admin/collection-points/${p.id}`, { method: 'DELETE' })).message);
          route();
        }, 'sm danger'))],
    ], rows, pointStatus === 'pending' ? 'Không có đề xuất nào đang chờ duyệt.' : 'Không có điểm thu gom nào.'),
  ];
}

// ---------- Phản hồi AI ----------

const feedbackState = { status: 'pending', page: 1 };

async function feedbackPage(actions) {
  const query = new URLSearchParams({ page: feedbackState.page, limit: 12 });
  if (feedbackState.status !== 'all') query.set('status', feedbackState.status);
  const [res, categories] = await Promise.all([api(`/admin/feedbacks?${query}`), api('/categories')]);
  actions.push(button('Tải bộ ảnh đã duyệt (ZIP)', downloadDataset));

  const card = (f) => {
    const src = imageSrc(f.image_url);
    const label = h('select', { 'aria-label': 'Nhãn đúng' }, categories.map((c) => h('option', { value: c.code }, c.name)));
    label.value = f.suggested_category.code;
    const review = (body, message) => async () => {
      await api(`/admin/feedbacks/${f.id}/review`, { method: 'PATCH', body: body() });
      toast(message);
      route();
    };
    return h('article', { class: 'card' },
      src ? h('img', { src, alt: `Ảnh quét #${f.scan_id}`, loading: 'lazy' }) : h('div', { class: 'noimg' }, 'Không có ảnh'),
      h('div', { class: 'card-body' },
        h('dl', { class: 'facts' },
          h('dt', {}, 'AI đoán'), h('dd', {}, `${f.predicted_category.name} (${pct(f.confidence)})`),
          h('dt', {}, 'Người dùng'), h('dd', {}, h('strong', {}, f.suggested_category.name)),
          f.verified_category && [h('dt', {}, 'Nhãn chốt'), h('dd', {}, f.verified_category.name)],
          f.note && [h('dt', {}, 'Ghi chú'), h('dd', {}, f.note)],
          h('dt', {}, 'Gửi lúc'), h('dd', {}, time(f.created_at)),
          f.holdout_model_version && [h('dt', {}, 'Đánh giá'), h('dd', {}, f.holdout_model_version)],
          f.trained_model_version && [h('dt', {}, 'Đã train'), h('dd', {}, f.trained_model_version)]),
        f.review_status === 'pending'
          ? [h('label', { class: 'field' }, h('span', {}, 'Nhãn đúng'), label),
            h('div', { class: 'row' },
              button('Duyệt', review(() => ({ status: 'approved', verified_category_code: label.value }), 'Đã duyệt, ảnh được đưa vào bộ train.'), 'primary'),
              button('Từ chối', review(() => ({ status: 'rejected' }), 'Đã từ chối phản hồi.')))]
          : h('div', {}, reviewTag(f.review_status))));
  };

  return [
    tabs([...Object.entries(REVIEW), ['all', 'Tất cả']], feedbackState.status, (status) => { Object.assign(feedbackState, { status, page: 1 }); route(); }),
    res.data.length ? h('div', { class: 'cards' }, res.data.map(card)) : empty(feedbackState.status === 'pending' ? 'Không có phản hồi nào đang chờ duyệt.' : 'Không có phản hồi nào.'),
    res.total > res.limit ? h('div', { class: 'panel' }, pager(res, (p) => { feedbackState.page = p; route(); })) : null,
  ];
}

async function downloadDataset() {
  const res = await api('/admin/dataset/export', { raw: true });
  const url = URL.createObjectURL(await res.blob());
  h('a', { href: url, download: 'ecosnap-feedback-dataset.zip' }).click();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

// ---------- Model AI ----------

async function modelsPage(actions) {
  const rows = await api('/admin/models');
  actions.push(button('Đăng model mới', publishModel, 'primary'));
  return [table([
    ['Phiên bản', (m) => [h('strong', {}, m.version), h('span', { class: 'sub' }, `${m.architecture}, ${m.runtime}`)]],
    ['Ghi chú', (m) => m.notes || '—'],
    ['Ngày đăng', (m) => time(m.created_at)],
    ['Tệp', (m) => (imageSrc(m.download_url) ? h('a', { href: imageSrc(m.download_url), download: '' }, 'Tải .tflite') : 'Đóng gói sẵn trong app')],
    ['Trạng thái', (m) => (m.is_active ? tag('Đang phát hành') : h('span', { class: 'muted' }, 'Không dùng'))],
  ], rows, 'Chưa có phiên bản model nào.')];
}

function publishModel() {
  formDialog({
    title: 'Đăng model mới',
    submit: 'Đăng model',
    fields: [
      { name: 'version', label: 'Phiên bản', required: true, maxLength: 50, placeholder: 'mobilenetv3_v1.1.0', full: true },
      { name: 'file', label: 'Tệp model', type: 'file', accept: '.tflite', required: true, full: true, hint: 'Tối đa 25 MB.' },
      { name: 'notes', label: 'Ghi chú', type: 'textarea', placeholder: 'val_accuracy=0.91', full: true },
      { name: 'activate', label: 'Đặt làm phiên bản mới nhất trên máy chủ', type: 'checkbox' },
    ],
    onSubmit: async (v) => {
      const body = new FormData();
      body.set('version', v.version);
      body.set('notes', v.notes);
      body.set('activate', v.activate);
      body.set('file', v.file);
      await api('/admin/models', { method: 'POST', body });
      return `Đã đăng ${v.version}.`;
    },
  });
}

// ---------- Cơ sở dữ liệu ----------

const dbState = { table: 'users', page: 1 };

async function databasePage() {
  const [tables, data] = await Promise.all([
    api('/admin/database/tables'),
    api(`/admin/database/tables/${encodeURIComponent(dbState.table)}?page=${dbState.page}&limit=25`),
  ]);
  const cell = (value, col) => {
    if (value == null) return h('td', { class: 'null' }, 'NULL');
    return h('td', { title: col.masked ? 'Giá trị bí mật, không hiển thị' : value }, value);
  };
  return [
    h('p', { class: 'muted' }, 'Chỉ xem. Mật khẩu, token, mã OTP và mã QR được che. Muốn sửa dữ liệu, dùng các mục quản lý ở bên trái.'),
    h('div', { class: 'db' },
      h('div', { class: 'panel db-list' }, tables.map((t) =>
        h('button', { type: 'button', 'aria-pressed': String(t.name === dbState.table), onclick: () => { Object.assign(dbState, { table: t.name, page: 1 }); route(); } },
          h('span', {}, t.name), h('span', { class: 'muted' }, num(t.row_count))))),
      h('div', { class: 'panel' },
        h('div', { class: 'scroll' }, h('table', { class: 'data' },
          h('thead', {}, h('tr', {}, data.columns.map((c) => h('th', { scope: 'col' }, c.name, h('small', {}, c.type + (c.primary_key ? ', khóa chính' : '')))))),
          h('tbody', {}, data.rows.map((r) => h('tr', {}, r.map((v, i) => cell(v, data.columns[i]))))))),
        data.rows.length ? null : h('div', { class: 'empty' }, 'Bảng chưa có dữ liệu.'),
        pager(data, (p) => { dbState.page = p; route(); }))),
  ];
}

// ---------- Điều hướng & phiên ----------

const PAGES = {
  overview: ['Tổng quan', overviewPage],
  users: ['Người dùng', usersPage],
  partners: ['Cửa hàng đối tác', partnersPage],
  plants: ['Cây xanh', plantsPage],
  points: ['Điểm thu gom', pointsPage],
  feedback: ['Phản hồi AI', feedbackPage],
  models: ['Model AI', modelsPage],
  database: ['Cơ sở dữ liệu', databasePage],
};
let shownPage = null;

function setBadges(stats) {
  const counts = { feedback: stats.pending_feedbacks, points: stats.pending_points };
  for (const link of $('nav').children) {
    link.querySelector('.count')?.remove();
    const n = counts[link.hash.slice(1)];
    if (n) link.append(h('span', { class: 'count', 'aria-label': `${n} mục chờ duyệt` }, num(n)));
  }
}

async function route() {
  if (!me) return;
  const key = location.hash.slice(1) in PAGES ? location.hash.slice(1) : 'overview';
  const [title, render] = PAGES[key];
  const seq = ++renderSeq;
  const changed = key !== shownPage;
  shownPage = key;

  document.title = `${title} | EcoSnap Quản trị`;
  $('title').textContent = title;
  for (const link of $('nav').children) {
    if (link.hash === `#${key}`) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  }
  if (changed) {
    $('actions').replaceChildren();
    $('view').replaceChildren(h('p', { class: 'muted' }, 'Đang tải…'));
    $('title').focus({ preventScroll: true });
    window.scrollTo(0, 0);
  }
  $('view').setAttribute('aria-busy', 'true');

  // Chỉ gắn kết quả nếu người dùng chưa chuyển sang trang khác trong lúc chờ server
  try {
    const actions = [];
    const nodes = await render(actions);
    if (seq !== renderSeq) return;
    $('actions').replaceChildren(...actions);
    $('view').replaceChildren(...nodes.filter(Boolean));
  } catch (err) {
    if (seq !== renderSeq || !me) return;
    $('view').replaceChildren(h('div', { class: 'panel empty' }, h('p', {}, err.message), h('br'), button('Thử lại', route)));
  } finally {
    if (seq === renderSeq) $('view').removeAttribute('aria-busy');
  }
  if (seq === renderSeq && me && key !== 'overview') api('/admin/stats').then(setBadges).catch(() => {});
}

function showLogin(message) {
  me = null;
  renderSeq++;
  shownPage = null;
  sessionStorage.removeItem(TOKEN_KEY);
  document.querySelectorAll('dialog').forEach((d) => d.close());
  $('view').replaceChildren();
  $('shell').hidden = true;
  $('login').hidden = false;
  document.title = 'Đăng nhập | EcoSnap Quản trị';
  $('login-error').textContent = message || '';
  $('login-error').hidden = !message;
  $('login-form').elements.identifier.focus();
}

function showShell(user) {
  me = user;
  $('me').textContent = user.full_name || user.username;
  $('login').hidden = true;
  $('shell').hidden = false;
  route();
}

$('login-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const form = e.currentTarget;
  const submit = form.querySelector('button');
  $('login-error').hidden = true;
  submit.disabled = true;
  try {
    const res = await api('/auth/login', { method: 'POST', body: { email: form.elements.identifier.value.trim(), password: form.elements.password.value } });
    sessionStorage.setItem(TOKEN_KEY, res.token);
    if (res.user.role !== 'admin') {
      await api('/auth/logout', { method: 'POST' }).catch(() => {});
      showLogin('Tài khoản này không có quyền quản trị.');
      return;
    }
    form.reset();
    showShell(res.user);
  } catch (err) {
    $('login-error').textContent = err.message;
    $('login-error').hidden = false;
  } finally {
    submit.disabled = false;
  }
});

$('logout').addEventListener('click', async () => {
  await api('/auth/logout', { method: 'POST' }).catch(() => {});
  showLogin();
});

window.addEventListener('hashchange', route);
$('nav').append(...Object.entries(PAGES).map(([key, [title]]) => h('a', { href: `#${key}` }, title)));

(async () => {
  if (!sessionStorage.getItem(TOKEN_KEY)) return showLogin();
  try {
    const user = await api('/auth/me');
    if (user.role !== 'admin') return showLogin('Tài khoản này không có quyền quản trị.');
    showShell(user);
  } catch (err) {
    showLogin(err.message);
  }
})();
