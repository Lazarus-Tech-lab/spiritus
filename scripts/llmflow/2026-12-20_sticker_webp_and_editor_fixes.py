"""Фиксы стикеров: WebP вместо WebM (прозрачный фон), ластик и подписи в редакторе, окно пака по тапу.

Прозрачный фон: раньше конвертация шла в WebM VP9, а плеер Android (VideoView /
MediaMetadataRetriever) не показывает альфу VP9 — стикер отображался чёрным.
Теперь FfmpegPort.imageToWebm -> imageToWebp (libwebp, alpha_q 100), стикер остаётся
картинкой image/webp, снапшот-вложение и storageKey — .webp. Android рисует стикер через
Image по сигнатуре файла (RIFF....WEBP), старые WebM остаются на VideoView.

Редактор: ластик получил непрозрачный цвет (strokeInk: DST_OUT вырезает по альфе
источника — color=0 ничего не стирал), добавлена кнопка «Добавить подпись», тап
по подписи выбирает её, размер подписи применяется через onValueChangeFinished.

Тап по стикеру в чате: StickerPackSheet (ModalBottomSheet) вместо навигации —
ChatScreen остаётся в композиции и играющий фоновый плеер не останавливается.

Версии: backend 1.18.0 -> 1.19.0, Android 1.16.0 -> 1.17.0 (versionCode 31 -> 32).
"""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'

d = json.loads(open(LF, 'rb').read().decode('utf-8'))
m = json.loads(open(MF, 'rb').read().decode('utf-8'))

# --- 1. Текстовые замены «WebM -> WebP с альфой» (кроме истории в changelog) ---
REPL = [
    ('PNG/WebP -> WebM 512x512 синхронно', 'PNG/WebP -> WebP 512x512 с альфой синхронно'),
    ('синхронно: PNG -> WebM VP9 512x512', 'синхронно: PNG/WebP -> WebP с альфой 512x512'),
    ('PNG -> WebM VP9 512x512 (стикеры, синхронно)', 'PNG/WebP -> WebP 512x512 с альфой (стикеры, синхронно)'),
    ('стикеры PNG -> WebM VP9 512x512 синхронно', 'стикеры PNG/WebP -> WebP 512x512 с альфой синхронно'),
    ("сконвертировать ffmpeg'ом в WebM VP9 512x512 (ресайз/паддинг), записать stickers/{uuid}.webm",
     "сконвертировать ffmpeg'ом в WebP 512x512 с альфой (ресайз/паддинг), записать stickers/{uuid}.webp"),
    ('записать PNG (конвертация в WebM на лету)', 'записать PNG/WebP (конвертация в WebP с альфой на лету)'),
    ('конвертация в WebM на лету', 'конвертация в WebP с альфой на лету'),
    ('с синхронной конвертацией в WebM', 'с синхронной конвертацией в WebP с альфой'),
    ('PNG -> WebM 512x512 синхронно', 'PNG/WebP -> WebP 512x512 с альфой синхронно'),
    ('PNG -> WebM (512x512) синхронно', 'PNG/WebP -> WebP (512x512) с альфой синхронно'),
    ('Отдать WebM стикера', 'Отдать стикер (WebP с альфой, старые — WebM)'),
    ('Отдать WebM: публичный пак', 'Отдать файл стикера: публичный пак'),
    ('стикеры — stickers/{uuid}.webm', 'стикеры — stickers/{uuid}.webp'),
    ('webm: stickers/{uuid}.webm', 'webp: stickers/{uuid}.webp'),
    ('Стикер (WebM 512x512)', 'Стикер (WebP 512x512 с альфой)'),
    ('Только WebM 512x512 (VP9), сконвертирован из PNG синхронно при загрузке',
     'Только WebP 512x512 с альфой, сконвертирован из PNG/WebP синхронно при загрузке'),
    ('Стикерпаки: создание паков любыми пользователями (название, описание), загрузка PNG с синхронной конвертацией в WebM',
     'Стикерпаки: создание паков любыми пользователями (название, описание), загрузка PNG/WebP с синхронной конвертацией в WebP с альфой'),
]

changed_paths = []

def walk(o, path=''):
    if isinstance(o, dict):
        for k, v in o.items():
            walk(v, path + '/' + str(k))
    elif isinstance(o, list):
        for i, v in enumerate(o):
            walk(v, path + f'[{i}]')
    elif isinstance(o, str) and '/changelog' not in path:
        s = o
        for a, b in REPL:
            s = s.replace(a, b)
        if s != o:
            changed_paths.append(path)
            return s
    return o

def apply(o, path=''):
    if isinstance(o, dict):
        for k in list(o.keys()):
            o[k] = apply(o[k], path + '/' + str(k))
        return o
    elif isinstance(o, list):
        for i in range(len(o)):
            o[i] = apply(o[i], path + f'[{i}]')
        return o
    elif isinstance(o, str) and '/changelog' not in path:
        for a, b in REPL:
            o = o.replace(a, b)
        return o
    return o

d['components_diagram'] = apply(d.get('components_diagram', {}), '/components_diagram')
d['db_schema_diagram'] = apply(d.get('db_schema_diagram', {}), '/db_schema_diagram')
d['saved_services'] = apply(d.get('saved_services', []), '/saved_services')
for i, diag in enumerate(d['diagrams']):
    apply(diag, f'/diagrams[{i}]')

# --- 2. Подъём версий изменённых узлов/рёбер/компонентов ---
bumped = []
manifest = m['intent']['elements']

def bump_node(diag, nid, notes_add=None):
    for n in diag['nodes']:
        if n['id'] == nid:
            n['template_version'] = n.get('template_version', 0) + 1
            if notes_add:
                key = 'notes' if 'notes' in n else 'desc'
                n[key] = ((n.get(key) or '') + '\n' + notes_add).strip()
            bumped.append(nid)
            el = manifest.get(nid)
            if el and 'expected_version' in el:
                el['expected_version'] = n['template_version']
            return
    raise SystemExit('узел не найден: ' + nid)

dg0 = d['diagrams'][0]
bump_node(dg0, 'arch_ctrl_stickerpack')
bump_node(dg0, 'arch_svc_stickerpack',
          notes_add=('Фикс прозрачности (#13): стикер хранится как WebP-картинка — storageKey '
                     'stickers/{uuid}.webp, contentType image/webp; снапшот отправленного стикера '
                     'получает имя sticker-<id>.webp. Старые стикеры (video/webm) отдаются без изменений.'))
bump_node(dg0, 'arch_fs',
          notes_add='Фикс прозрачности: стикеры — stickers/{uuid}.webp (раньше .webm); старые файлы .webm остаются в хранилище и читаются.')
bump_node(dg0, 'arch_ffmpeg',
          notes_add=('Фикс прозрачности (#13): PNG/WebP -> WebP 512x512 с альфой (libwebp, -alpha_q 100, '
                     '-frames:v 1) вместо WebM VP9 — плеер Android не рисовал альфу VP9, прозрачный фон '
                     'стикера был чёрным. Контент-тип image/webp.'))
bump_node(dg0, 'arch_client',
          notes_add=('Стикеры: (1) редактор — ластик стирает непрозрачной кистью (strokeInk, DST_OUT '
                     'раньше получал color=0 и ничего не вырезал), кнопка «Добавить подпись», тап по '
                     'подписи выделяет её, размер применяется по отпусканию слайдера; (2) стикер '
                     'рисуется Image по сигнатуре файла (RIFF....WEBP) — старые WebM остаются на '
                     'VideoView, кэш один на stickerId (без .webm в ключе); (3) тап по стикеру в чате '
                     'открывает StickerPackSheet (ModalBottomSheet поверх чата) с установкой пака — '
                     'фоновый плеер не останавливается, навигация только по «Открыть пак».'))

for e in dg0.get('edges', []):
    if e['id'] in ('arch_e_svcsticker_ffmpeg', 'arch_e_fs_stickerfile') or 'stickers/{uuid}' in (e.get('label') or ''):
        if 'WebM' in (e.get('label') or '') or 'webm' in (e.get('label') or ''):
            e['template_version'] = e.get('template_version', 0) + 1
            bumped.append(e['id'])
            el = manifest.get(e['id'])
            if el and 'expected_version' in el:
                el['expected_version'] = e['template_version']

for n in d['components_diagram']['nodes']:
    if n['id'] in ('comp_ffmpeg_adapter', 'dto_sticker_response'):
        n['template_version'] = n.get('template_version', 0) + 1
        bumped.append('components:' + n['id'])
        el = manifest.get(n['id'])
        if el and 'expected_version' in el:
            el['expected_version'] = n['template_version']

for n in d['db_schema_diagram']['nodes']:
    if n['id'] == 'table_stickers':
        n['template_version'] = n.get('template_version', 0) + 1
        bumped.append('db:' + n['id'])
        el = manifest.get(n['id'])
        if el and 'expected_version' in el:
            el['expected_version'] = n['template_version']

for s in d['saved_services']:
    if s['id'] in ('comp_ffmpeg_adapter', 'dto_sticker_response'):
        s['version'] = s.get('version', 0) + 1
        bumped.append('service:' + s['id'])

# --- 3. Changelog ---
d['changelog'].append({
    'id': 'changelog_sticker_webp_and_editor_fixes',
    'date': '2026-12-20',
    'text': ('Стикеры: конвертация в WebP с альфой вместо WebM VP9 — прозрачный фон больше не '
             'чёрный (FfmpegPort.imageToWebp, storageKey .webp, снапшот sticker-<id>.webp); '
             'Android рисует стикер Image по сигнатуре файла, старые WebM на VideoView. '
             'Редактор: рабочий ластик (непрозрачный цвет для DST_OUT), кнопка «Добавить подпись», '
             'выбор подписи тапом и применение размера. Тап по стикеру в чате открывает окно пака '
             '(StickerPackSheet) поверх чата, чтобы не останавливать фоновый плеер. '
             'Версии: backend 1.19.0, Android 1.17.0.'),
    'elements': bumped,
})

sv = m['intent']['project_info'].get('spec_version', 0) + 1
m['intent']['project_info']['spec_version'] = sv

# Окончания строк — LF: в git оба файла хранятся в LF (см. git show HEAD:...).
open(LF, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
open(MF, 'wb').write((json.dumps(m, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
print('bumped:', bumped)
print('spec:', sv)
