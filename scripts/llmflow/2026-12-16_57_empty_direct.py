"""#57: пустой DIRECT-чат не появляется в списке чатов, профиль не создаёт чат при открытии."""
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

nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}

n = nodes['arch_svc_chat']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #57: GET /api/chats не показывает DIRECT-чаты без единого сообщения (для обоих участников).').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_svc_chat'] = n['template_version']

n = nodes['arch_client']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #57: вкладка медиа в профиле ищет существующий DIRECT без создания; пустые DIRECT скрыты из списка сервером.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_57_empty_direct', 'at': '2026-12-16 14:00:00', 'kind': 'fix',
    'text': 'Backend + Android (#57): пустой DIRECT-чат скрыт из списка GET /api/chats; вкладка медиа в профиле не создаёт чат при открытии.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])