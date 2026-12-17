"""Экран чатов: убрать поле ввода «Фильтр чатов» (поиск остаётся иконкой в шапке)."""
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

note('arch_client', 'Android: с экрана чатов убрано и поле ввода «Фильтр чатов» — текстовый поиск по списку убран, остаётся иконка поиска в шапке (глобальный поиск) и папки.')

d['changelog'].append({'id': 'changelog_chats_filter_field_removed', 'at': '2026-12-16 23:30:00', 'kind': 'refactor',
    'text': 'Android 1.11.5: с экрана чатов убрано поле ввода «Фильтр чатов» (фильтрация по названию) — остаются иконка поиска в шапке (глобальный поиск) и папки; строка chats_filter_hint удалена из обоих strings.xml. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
