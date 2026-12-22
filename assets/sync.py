"""Đưa hình trong assets/ sang app Android và website quản trị.

    python assets/sync.py           # cập nhật
    python assets/sync.py --check   # chỉ kiểm tra, thoát mã 1 nếu có bản sao bị lệch

App cần VectorDrawable (XML) nên SVG được chuyển đổi; website dùng bản sao nguyên vẹn. Hai bản sao
này được commit cùng mã nguồn vì Docker chỉ build từ thư mục backend/.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ASSETS = Path(__file__).resolve().parent
DRAWABLE = ASSETS.parent / 'android-app/app/src/main/res/drawable'
WEB = ASSETS.parent / 'backend/src/main/resources/static/admin/assets'

# Hình trong assets/ -> tên drawable trong app
ANDROID = {
    'common/wordmark.svg': 'wordmark',
    'default/logo.svg': 'logo_mark',
    'default/logo-on-dark.svg': 'logo_mark_white',
    'christmas/logo.svg': 'logo_mark_christmas',
    'christmas/scene/login-pines.svg': 'bg_login_pines_christmas',
}
# Tên icon -> drawable ở theme mặc định. Theme Giáng sinh dùng ic_xmas_nav_<tên>_active/_inactive.
ICONS = {
    'home': 'ic_home', 'history': 'ic_history', 'plants': 'ic_local_florist', 'map': 'ic_map',
    'profile': 'ic_person', 'dashboard': 'ic_dashboard', 'users': 'ic_group', 'points': 'ic_place',
    'catalog': 'ic_store', 'email': 'ic_email', 'scan': 'ic_qr_code_scanner',
    'stock': 'ic_inventory_2', 'stats': 'ic_insert_chart',
}
for _name, _drawable in ICONS.items():
    ANDROID[f'default/icons/{_name}.svg'] = _drawable
    ANDROID[f'christmas/icons/{_name}.svg'] = f'ic_xmas_nav_{_name}_inactive'
    ANDROID[f'christmas/icons/{_name}-active.svg'] = f'ic_xmas_nav_{_name}_active'

WEB_FILES = [
    'common/wordmark.svg', 'common/wordmark-on-dark.svg',
    'default/logo.svg', 'default/logo-on-dark.svg', 'default/app-icon.svg',
    'christmas/logo.svg', 'christmas/logo-on-dark.svg', 'christmas/app-icon.svg',
    'christmas/scene/tree.svg', 'christmas/scene/hills.svg', 'christmas/scene/grove.svg',
]

SVG = '{http://www.w3.org/2000/svg}'
PATH_ATTRS = {
    'd': 'pathData', 'fill': 'fillColor', 'stroke': 'strokeColor', 'stroke-width': 'strokeWidth',
    'stroke-linecap': 'strokeLineCap', 'stroke-linejoin': 'strokeLineJoin',
}


def to_vector_drawable(source):
    svg = ET.fromstring(source.read_text(encoding='utf-8'))
    x, y, width, height = svg.get('viewBox').split()
    if (x, y) != ('0', '0'):
        raise SystemExit(f'{source}: viewBox phải bắt đầu từ 0 0')
    attrs = {'width': f"{svg.get('width', width)}dp", 'height': f"{svg.get('height', height)}dp",
             'viewportWidth': width, 'viewportHeight': height}
    # currentColor: icon một màu, app tự nhuộm theo theme
    if any(p.get('fill') == 'currentColor' for p in svg):
        attrs['tint'] = '?attr/colorControlNormal'
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           *(f'    android:{k}="{v}"' for k, v in attrs.items())]
    out[-1] += '>'
    for path in svg:
        unknown = set(path.attrib) - set(PATH_ATTRS)
        if path.tag != SVG + 'path' or unknown:
            what = path.tag.replace(SVG, '') if path.tag != SVG + 'path' else ', '.join(sorted(unknown))
            raise SystemExit(f'{source}: app chỉ nhận thẻ <path> với {", ".join(PATH_ATTRS)}; gặp "{what}"')
        out.append('    <path')
        # SVG tự tô đen khi thiếu fill, Android thì không tô
        for name, value in {'fill': '#000000', **path.attrib}.items():
            if value != 'none':
                value = '@android:color/white' if value == 'currentColor' else value
                out.append(f'        android:{PATH_ATTRS[name]}="{value}"')
        out[-1] += ' />'
    return '\n'.join(out) + '\n</vector>\n'


def content(xml):
    """Nội dung vẽ, bỏ qua chú thích và cách xuống dòng để không ghi lại file khi hình không đổi."""
    return [(e.tag, {k: re.sub(r'\s+', ' ', v).strip() for k, v in e.attrib.items()}) for e in ET.fromstring(xml).iter()]


def main():
    check = '--check' in sys.argv[1:]
    jobs = [(DRAWABLE / f'{name}.xml', to_vector_drawable(ASSETS / src), content) for src, name in ANDROID.items()]
    jobs += [(WEB / src, (ASSETS / src).read_text(encoding='utf-8'), str) for src in WEB_FILES]
    changed = [(target, text) for target, text, key in jobs
               if not target.exists() or key(target.read_text(encoding='utf-8')) != key(text)]
    for target, text in changed:
        print(('Lệch: ' if check else 'Cập nhật: ') + target.relative_to(ASSETS.parent).as_posix())
        if not check:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text, encoding='utf-8', newline='\n')
    print(f'{len(changed)}/{len(jobs)} file {"bị lệch" if check else "được cập nhật"}')
    return 1 if check and changed else 0


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    sys.exit(main())
