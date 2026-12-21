"""#234: Веб-клиент показывает форматирование, спойлеры, цитаты, ссылки и хэштеги как Android, несколько фото — сеткой (#234)."""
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

note('arch_client', '#234: веб-клиент — стили текста как на Android (src/lib/textStyles.js — порт TextStyles/Hashtags с тем же синтаксисом и индексами; MessageBody.jsx: жирный/курсив/подчёркнутый/зачёркнутый/моно/блок кода/спойлер по клику/цитаты/ссылки только http(s)/mailto/хэштеги), превью в списке чатов без разметки, тап по #тегу фильтрует загруженные сообщения чата, 2+ фото — сеткой миниатюр; SECRET (nonce) — без разбора. Тесты node --test (npm test) в CI.')

d['changelog'].append({
    'id': 'changelog_234_web_parity',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Веб-клиент показывает форматирование, спойлеры, цитаты, ссылки и хэштеги как Android, несколько фото — сеткой (#234).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
