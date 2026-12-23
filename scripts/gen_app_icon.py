"""#338: иконка приложения Android из макета (призрак).

Вход — design/icon/app_icon_standard.svg и app_icon_minimal.svg (VTracer, из issue #338).
Выход:
  - drawable/ic_launcher_foreground.xml — передний план адаптивной иконки (стандартный вариант без фона,
    уменьшен до безопасной зоны); цвет фона — @color/ic_launcher_background (первый контур SVG);
  - drawable-<dpi>/ic_launcher_monochrome.png — тематическая иконка Android 13+ и
    drawable-<dpi>/ic_stat_note.png — значок уведомлений: силуэт минимального варианта, глаза и рот прозрачные.
Нужны Pillow и rsvg-convert. Запуск: python scripts/gen_app_icon.py
"""
import os, re, subprocess, tempfile
from PIL import Image, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'design', 'icon')
RES = os.path.join(ROOT, 'spiritus-android', 'app', 'src', 'main', 'res')

def svg_paths(path):
    s = open(path, encoding='utf-8').read()
    out = []
    for m in re.finditer(r'<path d="([^"]*)" fill="(#[0-9A-Fa-f]{6})" transform="translate\(([-\d.]+),([-\d.]+)\)"/>', s):
        d, fill, tx, ty = m.group(1), m.group(2), float(m.group(3)), float(m.group(4))
        res, xy = [], 0
        for t in re.findall(r'[MCZ]|-?\d+(?:\.\d+)?', d):  # VTracer: только абсолютные M, C, Z
            if t in 'MCZ':
                res.append(t); xy = 0
            else:
                res.append(('%.2f' % (float(t) + (tx if xy % 2 == 0 else ty))).rstrip('0').rstrip('.'))
                xy += 1
        out.append((' '.join(res), fill))
    return out

def foreground(svg, scale, out):
    paths = svg_paths(svg)
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- #338: иконка приложения — призрак (макет из issue, scripts/gen_app_icon.py); фон — @color/ic_launcher_background. -->',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             '    android:width="108dp"', '    android:height="108dp"',
             '    android:viewportWidth="2048"', '    android:viewportHeight="2048">',
             f'    <group android:pivotX="1024" android:pivotY="1024" android:scaleX="{scale}" android:scaleY="{scale}">']
    for d, fill in paths[1:]:  # первый контур — фон на весь квадрат
        lines.append(f'        <path android:fillColor="{fill.upper()}" android:pathData="{d}" />')
    lines += ['    </group>', '</vector>', '']
    open(out, 'w', encoding='utf-8').write('\n'.join(lines))
    return paths[0][1]

def silhouette(png, size, pad, out):
    """Светлое тело — непрозрачно, фон (яркость ~109), глаза и рот (~40) — прозрачны; тонкие складки закрываются."""
    lum = Image.open(png).convert('L')
    mask = lum.point(lambda v: 255 if v > 135 else 0)
    mask = mask.filter(ImageFilter.MaxFilter(21)).filter(ImageFilter.MinFilter(21))
    inner = int(size * (1 - 2 * pad))
    white = Image.new('LA', (inner, inner), (255, 255))
    white.putalpha(mask.resize((inner, inner), Image.LANCZOS))
    canvas = Image.new('LA', (size, size), (255, 0))
    canvas.paste(white, ((size - inner) // 2, (size - inner) // 2))
    os.makedirs(os.path.dirname(out), exist_ok=True)
    canvas.convert('RGBA').save(out, optimize=True)

if __name__ == '__main__':
    bg = foreground(os.path.join(SRC, 'app_icon_standard.svg'), 0.6, os.path.join(RES, 'drawable', 'ic_launcher_foreground.xml'))
    print('фон иконки (values/colors.xml ic_launcher_background):', bg)
    with tempfile.TemporaryDirectory() as tmp:
        png = os.path.join(tmp, 'minimal.png')
        subprocess.run(['rsvg-convert', '-w', '2048', '-h', '2048', os.path.join(SRC, 'app_icon_minimal.svg'), '-o', png], check=True)
        for name, k in {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}.items():
            silhouette(png, int(24 * k), 0.04, os.path.join(RES, f'drawable-{name}', 'ic_stat_note.png'))
            silhouette(png, int(108 * k), 0.2, os.path.join(RES, f'drawable-{name}', 'ic_launcher_monochrome.png'))
    print('ok')
