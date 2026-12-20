"""GIF-стикеры полным стеком (ветка feature/gif-stickers, этапы 1–7).

Бэкенд: isSupportedImage принимает GIF (сигнатура GIF87a/GIF89a), FfmpegCliAdapter
детектит анимацию (GIF и WebP с флагом ANIM в VP8X) и конвертирует в настоящий
анимированный WebP (loop 0, ≤6 с, ≤15 fps); статика — прежняя команда.

Android: скелетон стикера в ленте вместо имени файла; редактор — живой предпросмотр
штриха/ластика и зум-аут (0.2..6, картинку можно уменьшить); анимация GIF/WebP-
стикеров в ленте и просмотрщике (ImageDecoder/AnimatedImageDrawable на API 28+,
детект VP8X ANIM, fallback — статичный кадр); GIF-редактор — только обрезка под
стикер, свой кодек (GifCodec: LZW, mean-cut палитра, сборка GIF89a) и экспорт
image/gif; spellcheck текста композера и экрана правки (системный
SpellCheckerSession, красное подчёркивание, BOM не поднимали).

Версии: backend 1.19.0 → 1.20.0, Android 1.17.0 → 1.18.0 (versionCode 33).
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

note('arch_ffmpeg',
     'GIF: детект сигнатур GIF87a/GIF89a и анимированного WebP (флаг ANIM в байте флагов VP8X), '
     'вход с анимацией конвертируется в настоящий анимированный WebP (loop 0, -t 6 -r 15, без '
     '-frames:v 1), статика — прежняя команда; имя входного файла подставляется по сигнатуре, '
     'ffmpeg сам выбирает demuxer.')

note('arch_svc_stickerpack',
     'isSupportedImage принимает PNG/WebP/GIF — по сигнатуре файла либо declaredContentType; '
     'тексты ошибок называют «PNG, WebP or GIF».')

note('arch_client',
     'GIF-стикеры: скелетон стикера в ленте вместо имени файла; редактор — живой предпросмотр '
     'штриха/ластика и зум-аут 0.2..6 (картинку можно уменьшить, пан внутри кадра); анимация '
     'GIF/анимированных WebP в ленте и просмотрщике (StickerAnimated через ImageView, детект '
     'VP8X ANIM/GIF, на API < 28 fallback на статичный кадр); GIF-редактор — только обрезка '
     'под стикер (инструменты рисования скрыты), свой GifCodec (LZW-кодировщик/декодер, '
     'mean-cut палитра по RGB565, сборка GIF89a) и экспорт image/gif; spellcheck текста '
     '(системный SpellCheckerSession, дебаунс 400 мс, красное подчёркивание — drawBehind в '
     'композере и visualTransformation в диалоге правки).')

d['changelog'].append({
    'id': 'changelog_gif_stickers',
    'date': '2026-12-20',
    'text': 'GIF-стикеры полным стеком (ветка feature/gif-stickers): бэкенд принимает GIF '
            '(сигнатура) и конвертирует в анимированный WebP (loop 0, ≤6 с, ≤15 fps, флаг ANIM '
            'в VP8X); Android — скелетон стикера, живой предпросмотр и зум-аут в редакторе, '
            'воспроизведение анимированных стикеров в ленте и просмотрщике (ImageDecoder, '
            'API 28+), GIF-редактор с обрезкой и своим кодеком (LZW + mean-cut палитра, экспорт '
            'image/gif), spellcheck в композере и диалоге правки (системный SpellCheckerSession, '
            'BOM не поднимали). Версии: backend 1.20.0, Android 1.18.0 (versionCode 33).',
    'elements': ['arch_ffmpeg', 'arch_svc_stickerpack', 'arch_client'],
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
