"""#313 (часть 4, P0 #4): одиночный чат — батч-путём, закрепы списка — одним батчем, «Просмотры» — профили пачкой."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']
n = next(x for x in nodes if x['id'] == 'arch_ctrl_chat')
n['notes'] = (n.get('notes') or '').rstrip() + (' #313: одиночный чат (GET /api/chats/{id} и др.) маппится батч-путём toChatResponses '
    '(профили участников и presence пачкой); закреплённые сообщения списка — одним toMessageResponses; «Просмотры» — профили читателей одним запросом.')
n['template_version'] = int(n.get('template_version') or 1) + 1
if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_single_chat_batch', 'at': '2026-12-24 05:30:00', 'kind': 'perf',
                       'text': 'Открытие чата и «Просмотры» — меньше запросов к базе: профили и закреплённые сообщения загружаются пачкой (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_ctrl_chat', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
