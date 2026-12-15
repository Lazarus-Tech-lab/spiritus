"""#27 уточнение: упоминания только в GROUP/CHANNEL (в DIRECT/SECRET/SELF «@ник» — обычный текст)."""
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
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
bumped = {}

def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_svc_message', 'Уточнение #27: упоминания разбираются только для GROUP/CHANNEL; в DIRECT/SECRET/SELF syncMentions очищает набор (пустой replace) — «@ник» там обычный текст.')
note('arch_svc_chat', 'mentionUnreadCount считается только для GROUP/CHANNEL (#27); в парах всегда 0 без запроса в репозиторий.')
note('arch_client', 'Уточнение #27: подсказки, подсветка и бейдж «@N» — только GROUP/CHANNEL; в DIRECT/SECRET/SELF «@ник» не выделяется и не подсказывается.')
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
