"""#206: Android, экран чата (#206): лента SECRET больше не расшифровывается целиком на каждое изменение (LRU-кэш), меньше пересч"""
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

note('arch_client', '#206: производительность экрана чата — ChatTimelineState кэширует расшифрованные тела SECRET (core/LruMemo, 2000 записей по nonce+шифротекст, сброс при смене ключа сессии) вместо расшифровки всей ленты на каждое изменение; в ChatScreen selectedMessages/deletableSelected — derivedStateOf, ключи дней разделителей считаются один раз на ленту, списки очереди отправки — remember, у элементов LazyColumn contentType (message/outbox).')

d['changelog'].append({
    'id': 'changelog_206_android_chat_perf',
    'at': '2026-12-21 13:00:00',
    'kind': 'perf',
    'text': 'Android, экран чата (#206): лента SECRET больше не расшифровывается целиком на каждое изменение (LRU-кэш), меньше пересчётов при рекомпозиции, contentType для переиспользования элементов ленты.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
