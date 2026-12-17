"""#98: подгрузка старых сообщений не откидывает прокрутку."""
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

note('arch_client', 'Android (#98): подгрузка старых сообщений сохраняет позицию по id якорного сообщения (после снятия индикатора загрузки), автоскролл вниз срабатывает по id последнего сообщения, а не по размеру списка — листание к началу переписки больше не откидывает назад.')

d['changelog'].append({'id': 'changelog_98_scroll_anchor', 'at': '2026-12-17 01:00:00', 'kind': 'fix',
    'text': 'Android 1.11.7 (#98): при загрузке старых сообщений ленту больше не откидывает назад. Позиция сохраняется по id первого видимого сообщения и восстанавливается после снятия индикатора загрузки (раньше индекс сдвигали служебный элемент и скрытые hello, а size-ключ автоскролла уводил к концу на коротких чатах). Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
