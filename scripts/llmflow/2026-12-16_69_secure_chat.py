"""#69: защита секретных чатов от скриншотов и записи экрана (FLAG_SECURE, только Android)."""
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
n = nodes['arch_client']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #69: экран SECRET-чата ставит окну Activity FLAG_SECURE (скриншоты/запись экрана и превью в «Недавних» скрыты) и снимает флаг при выходе/переходе в не-SECRET чат; предикат requiresSecureFlag (ui/SecureChat.kt), юнит-тест SecureChatTest.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_69_secure_chat', 'at': '2026-12-16 16:00:00', 'kind': 'feature',
    'text': 'Android (#69): FLAG_SECURE на время открытого SECRET-чата (скриншоты, запись экрана и превью в «Недавних» скрыты), снимается при выходе из чата; requiresSecureFlag (ui/SecureChat.kt) + SecureChatTest, ChatTimelineState.isSecretChat использует его.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
