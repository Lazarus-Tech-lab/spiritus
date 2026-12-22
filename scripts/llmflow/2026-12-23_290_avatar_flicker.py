"""#290: аватарка в ленте чатов мигала буквой при новом сообщении.

Android: ImageView.loadRemote — повторный вызов с тем же адресом при показанной картинке ничего не
делает; новая версия того же адреса (?v=updatedAt) не стирает старую картинку до загрузки новой.
"""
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
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' #290: ImageView.loadRemote не перезагружает тот же адрес и держит старую картинку при новой версии '
    '(?v=…) до загрузки — аватарки в ленте не мигают буквой при перепривязке строк.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_290_avatar_flicker',
    'at': '2026-12-23 03:00:00',
    'kind': 'fix',
    'text': 'Аватарки в ленте чатов больше не мигают буквой, когда приходит новое сообщение (#290).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
