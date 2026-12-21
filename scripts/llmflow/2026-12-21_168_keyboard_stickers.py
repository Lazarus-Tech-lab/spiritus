"""#168: Стикеры из клавиатуры Android отправляются как стикеры мессенджера: копируются один раз в приватный пак «Из клавиатуры» """
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client', '#168: стикеры из клавиатуры (commitContent) — одиночная вставленная картинка, похожая на стикер (core/KeyboardStickers: WebP или PNG с альфой, сторона ≤ 1024, ≤ 1 МБ, по заголовку файла), загружается в приватный пак владельца «Из клавиатуры» (data/KeyboardStickerImporter: isPublic=false, пак заполнен — следующий, «Из клавиатуры 2»…) и уходит обычным стикером; повтор того же файла (SHA-256, таблица на сервер+пользователя в SharedPreferences) берёт уже загруженный стикер, удалённый вручную — загружается заново. В SECRET и при ошибке — прежнее превью медиа. Бэкенд не менялся.')

d['changelog'].append({
    'id': 'changelog_168_keyboard_stickers',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Стикеры из клавиатуры Android отправляются как стикеры мессенджера: копируются один раз в приватный пак «Из клавиатуры» (#168).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
