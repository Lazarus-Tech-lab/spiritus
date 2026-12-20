"""Перемотка голосового тапом/свайпом по волне, как в Telegram (#136).

VoiceBubble: на WaveformBars навешаны detectTapGestures (перемотка в точку) и
detectDragGestures (живое перетаскивание: scrubbing/scrubMs подсвечивают волну,
по отпусканию — seekTo). Работает и на паузе, и во время воспроизведения; плеер
ещё не подготовлен (durationMs=0) — жест игнорируется.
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
     'Перемотка голосового (#136): тап и свайп по WaveformBars — seekTo (scrubbing/scrubMs '
     'показывают позицию во время перетаскивания, отпускание применяет); жест игнорируется, '
     'пока плеер не подготовлен (durationMs=0).')

d['changelog'].append({
    'id': 'changelog_voice_seek_swipe',
    'at': '2026-12-20 10:45:00',
    'kind': 'feat',
    'text': 'Перемотка голосового сообщения, как в Telegram (#136): тап по волне — перемотка '
            'в точку, свайп — живое перетаскивание с подсветкой позиции и seekTo по '
            'отпусканию; работает и на паузе, и во время воспроизведения. Проверка: '
            'assembleDebug + testDebugUnitTest.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
