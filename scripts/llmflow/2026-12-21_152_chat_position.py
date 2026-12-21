"""#152: Позиция чата сохраняется между входами и после окна «Инфо» (#152): ChatScrollStore хранит якорь ленты по чатам, ChatScre"""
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

note('arch_client', '#152: позиция ленты чата (id верхнего видимого сообщения + смещение) хранится в SharedPreferences chat_scroll (core/ChatScrollStore.kt, ScrollAnchor); ChatScreen восстанавливает её при первой загрузке вместо прокрутки вниз и сохраняет при прокрутке; у самого низа позиция не хранится. Покрывает выход/вход в чат и возврат из «Инфо».')

d['changelog'].append({
    'id': 'changelog_152_chat_position',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Позиция чата сохраняется между входами и после окна «Инфо» (#152): ChatScrollStore хранит якорь ленты по чатам, ChatScreen восстанавливает его при первой загрузке; у самого низа чат открывается внизу.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
