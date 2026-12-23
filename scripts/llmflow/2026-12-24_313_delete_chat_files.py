"""#313 (часть 6, P0 #5): удаление чата — файлы после коммита."""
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
n = next(x for x in nodes if x['id'] == 'arch_svc_chat')
n['notes'] = (n.get('notes') or '').rstrip() + (' #313: deleteChat — файлы вложений удаляются после коммита (раньше дисковый I/O внутри транзакции).')
n['template_version'] = int(n.get('template_version') or 1) + 1
if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_delete_chat_files', 'at': '2026-12-24 06:30:00', 'kind': 'perf',
                       'text': 'Удаление группы или канала: файлы стираются после сохранения изменений в базе (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_svc_chat', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
