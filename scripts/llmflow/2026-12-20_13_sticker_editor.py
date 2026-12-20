"""#13 (B2): редактор стикера на телефоне — обрезка, ластик, обводка, текст, WebP 512×512.

Android: ui/StickerEditor.kt — полноэкранный редактор с квадратным кадром (cover-зум,
панорама с ограничением), стирающим ластиком (DST_OUT на offscreen-слое), свободной
обводкой и подписью (цвет, размер, перетаскивание). Экспорт в 512×512 WebP с альфой
(Bitmap.compress WEBP, quality 90). Навигация: Dest.StickerEditor(packId) из
StickerPackScreen, событие vm.notifyStickerPacksChanged() обновляет список паков.
Строки — в отдельном values/strings_sticker_editor.xml (обе локали).

Бэкенд: StickerPackService.isSupportedImage принимает PNG и WebP по сигнатуре
(RIFF....WEBP) или по declaredContentType; FfmpegPort.pngToWebm → imageToWebm
(имя входного файла in.png/in.webp по сигнатуре, ffmpeg сам определяет demuxer).
Сборка WebP с альфой проверена реальным ffmpeg в V4FlowIntegrationTest.

Версии: backend 1.15.0 → 1.16.0, Android 1.14.0 → 1.15.0 (versionCode 29 → 30).
"""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client',
     '#13: Android — ui/StickerEditor.kt, Dest.StickerEditor(packId) из StickerPackScreen; '
     'квадратный кадр с cover-зумом и панорамой, ластик (DST_OUT на offscreen-слое), свободная '
     'обводка, подпись (цвет/размер/перетаскивание), экспорт 512×512 WebP с альфой; '
     'vm.notifyStickerPacksChanged() обновляет StickersScreen и StickerPackScreen; '
     'строки strings_sticker_editor.xml (обе локали).')

note('arch_svc_stickerpack',
     '#13: isSupportedImage принимает PNG и WebP (сигнатура PNG / RIFF....WEBP или '
     'declaredContentType image/png|image/webp); ошибка «sticker must be a PNG or WebP image». '
     'Экспорт из редактора на Android — WebP с альфой, поэтому контракт расширен.')

note('arch_ctrl_stickerpack',
     '#13: сводка операции — «PNG/WebP -> WebM 512x512 синхронно» (было «PNG -> WebM»).')

note('arch_ffmpeg',
     '#13: FfmpegPort.pngToWebm → imageToWebm; имя входного файла in.png/in.webp по сигнатуре '
     '(ffmpeg сам определяет demuxer, подсказка расширением убирает неоднозначность).')

d['changelog'].append({
    'id': 'changelog_13_sticker_editor',
    'at': '2026-12-20 06:40:00',
    'kind': 'feat',
    'text': 'backend 1.16.0 + Android 1.15.0 (#13): редактор стикера на телефоне. '
            'Из любой картинки (JPEG/PNG/HEIC/WebP/GIF): обрезка (квадратный кадр, cover-зум, '
            'панорама), ручной ластик фона кистью (DST_OUT на offscreen-слое, прозрачность), '
            'свободная обводка (цвет/толщина), подпись (цвет, размер, перетаскивание), экспорт '
            'в 512×512 WebP с альфой. Бэкенд: isSupportedImage принимает PNG и WebP по сигнатуре; '
            'imageToWebm (было pngToWebm), имя входного файла по сигнатуре. Android: '
            'ui/StickerEditor.kt, Dest.StickerEditor, vm.notifyStickerPacksChanged(), строки в '
            'strings_sticker_editor.xml. Тесты: StickerEditorLogicTest (геометрия кадра), '
            'StickerPackServiceTest.isSupportedImage, V4FlowIntegrationTest (WebP + отказ от GIF).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
