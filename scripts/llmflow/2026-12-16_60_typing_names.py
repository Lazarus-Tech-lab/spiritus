"""#60: «Имя печатает…» — в группе с именами и в списке чатов вместо превью (только Android)."""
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
n['notes'] = ((n.get('notes') or '').rstrip() + ' #60: подпись «печатает…» с именами (1 — «Аня печатает…», 2 — «Аня и Борис печатают…», 3+ — «Аня и ещё N печатают…», неизвестное имя — «Кто-то печатает…», ui/ChatTyping.kt); в списке чатов строка чата заменяется на «Имя печатает…» цветом primary и гаснет через 6 с без новых событий chat.typing; список на chat.typing не перечитывается; свои события игнорируются.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_60_typing_names', 'at': '2026-12-16 13:00:00', 'kind': 'feature',
    'text': 'Android (#60): «Имя печатает…» — в групповых чатах подпись с именами печатающих (чистая функция typingLabel + юнит-тест), в списке чатов строка заменяется на «Имя печатает…» (primary) и гаснет через 6 с; неизвестные участники — перечитывание chatInfo и «Кто-то печатает…».'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])