"""#366: Меню сообщения при открытой клавиатуре открывается у самого сообщения, а не там, где оно было до закрытия клавиатуры (#366)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#366: меню сообщения при открытой клавиатуре — сначала клавиатура уезжает и лента перестраивается, затем меню у актуального положения сообщения (ChatScreen.openMessageMenu, вид ищется заново по id)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_366_menu_keyboard', 'at': '2026-12-24 02:25:00', 'kind': 'fix',
                       'text': "Меню сообщения при открытой клавиатуре открывается у самого сообщения, а не там, где оно было до закрытия клавиатуры (#366)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
