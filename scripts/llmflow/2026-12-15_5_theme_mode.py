"""#5: режим темы (как в системе / светлая / тёмная / по расписанию) отдельно от палитры — Android 1.5.0."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' Android 1.5.0 (#5): тема = палитра (dynamic / material / vim:<name>) + режим (system / light / dark / schedule,'
    ' ночь по умолчанию 22:00–07:00); старые id material_dark, vim:x:dark читаются как палитра + режим без миграции.'
    ' Иконки статус-бара следуют режиму приложения. Чисто клиентская настройка, API не меняется.')
n['template_version'] = int(n['template_version']) + 1
d['changelog'].append({'id': 'changelog_5_theme_mode', 'at': '2026-12-15 23:00:00', 'kind': 'feature',
    'text': 'Android 1.5.0 (#5): режим темы отдельно от палитры — как в системе, светлая, тёмная, по расписанию; переключатель «Ночной режим» меняет только режим. Бэкенд не менялся.'})
save(LF, d)
m = load(MF)
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
