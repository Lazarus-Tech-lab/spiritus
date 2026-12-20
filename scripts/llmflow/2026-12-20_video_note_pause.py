"""Кружок в чате: пауза тапом по центру + обод/точка прогресса толще на паузе.

Баг: тап по центру раскрытого кружка не ставил паузу — жест перехватывал слой
перемотки по кольцу (matchParentSize + pointerInput), а TextureView под ним
тап не получал. Тап/удержание теперь ловит сам слой обода: у края — перемотка,
по центру — пауза/продолжение (удержание и свайп не перехватываются). На паузе
белый обод становится толще (4→6 dp) и рисуется точка текущего прогресса
(5→7 dp на паузе); точки раньше не было вовсе.

Бэкенд/контракт не менялись. входит в Android 1.19.0 (versionCode 35).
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
     'Кружок в ленте: пауза/продолжение тапом по центру раскрытого круга — жест ловит '
     'слой обода перемотки (у края — перемотка по кольцу, по центру — тап; удержание и '
     'свайп не перехватываются, меню сообщения и прокрутку ленты обрабатывают как раньше). '
     'На паузе белый обод толще (4→6 dp) и рисуется точка текущего прогресса (на паузе 7 dp, '
     'иначе 5 dp) — раньше точки не было.')

d['changelog'].append({
    'id': 'changelog_video_note_pause',
    'date': '2026-12-20',
    'text': 'Кружок в чате: починена пауза — тап по центру раскрытого круга больше не '
            'перехватывается слоем перемотки по кольцу, пауза/продолжение ставится тапом; '
            'на паузе обод прогресса становится толще (4→6 dp) и добавлена точка текущего '
            'прогресса (5→7 dp на паузе). Бэкенд/контракт без изменений, входит в '
            'Android 1.19.0 (versionCode 35).',
    'elements': ['arch_client'],
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
