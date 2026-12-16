"""#69 (r2): FLAG_SECURE вынесен в общий SecureWindowEffect и держится также в поиске по SECRET-чату."""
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

n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = ((n.get('notes') or '').rstrip() + ' Уточнение #69: общий composable SecureWindowEffect (ui/SecureChat.kt) ставит/снимает FLAG_SECURE; используется в ChatScreen и SearchInChatScreen (поиск по SECRET-чату тоже под защитой, тип чата грузится асинхронно); в onDispose флаг снимается безусловно.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_69_secure_chat_r2', 'at': '2026-12-16 16:40:00', 'kind': 'fix',
    'text': 'Android (#69, r2): FLAG_SECURE вынесен в общий SecureWindowEffect (ui/SecureChat.kt) — защита держится и на SearchInChatScreen для SECRET-чата (тип грузится асинхронно), снимается безусловно в onDispose; ChatScreen и SearchInChatScreen используют помощник.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
