"""#50: тематическая иконка Android 13+ — слой monochrome в adaptive-icon."""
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
n['notes'] = ((n.get('notes') or '').rstrip() + ' #50: тематическая иконка Android 13+ — в adaptive-icon (ic_launcher и ic_launcher_round) добавлен слой monochrome (drawable/ic_launcher_monochrome.xml, силуэт пузыря с вырезанными строками через evenOdd).').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_50_themed_icon', 'at': '2026-12-16 16:00:00', 'kind': 'feature',
    'text': 'Android 1.11.0 (#50): тематическая иконка Android 13+ — слой monochrome в ic_launcher/ic_launcher_round (monochrome-вектор пузыря с вырезанными строками), тест ThemedIconTest.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
