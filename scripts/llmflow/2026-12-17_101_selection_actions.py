"""#101: долгое нажатие сразу выделяет сообщение, действия — в нижней панели SelectionActionBar."""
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
n['notes'] = ((n.get('notes') or '').rstrip() + ' #101: долгое нажатие на сообщение сразу включает мультивыбор (выделяет его); меню сообщения MessageActionsDialog убрано. Действия над одним выбранным сообщением — быстрые реакции и кнопки ответа/правки/копирования/закрепления/прочтений/реакций/скачивания/открытия — в нижней панели SelectionActionBar (ui/ChatSelection.kt) по чистой функции availableMessageActions; сверху остаётся SelectionTopBar (Выбрано: N, переслать, удалить). При нескольких выбранных сообщениях нижняя панель не показывается.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_101_selection_actions', 'at': '2026-12-17 11:10:00', 'kind': 'feature',
    'text': 'Android (#101): долгое нажатие на сообщение сразу включает мультивыбор; меню сообщения (MessageActionsDialog) убрано, действия над одним выбранным сообщением — быстрые реакции и кнопки ответа/правки/копирования/закрепления/прочтений/реакций/скачивания/открытия — в нижней панели SelectionActionBar (ui/ChatSelection.kt) по чистой функции availableMessageActions; сверху остаётся SelectionTopBar (Выбрано: N, переслать, удалить).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
