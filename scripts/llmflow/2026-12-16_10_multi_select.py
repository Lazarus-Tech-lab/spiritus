"""#10: мультивыбор сообщений → переслать/удалить."""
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

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

# Android-клиент: мультивыбор сообщений
note('arch_client', 'Android (#10): мультивыбор сообщений → переслать/удалить — «Выбрать» в меню сообщения включает режим выбора, тап/долгое нажатие переключает сообщение (рамка), шапка «Выбрано: N» с пересылкой (ForwardPicker принимает список id) и удалением только своих (сервер deleteOwn) с подтверждением, поле ввода скрыто, «Назад» выходит; ui/ChatSelection.kt (SelectionTopBar, Set.toggle).')

d['changelog'].append({'id': 'changelog_10_multi_select', 'at': '2026-12-16 19:00:00', 'kind': 'feature',
    'text': 'Android 1.11.2 (#10): мультивыбор сообщений → переслать/удалить. «Выбрать» в меню сообщения включает режим выбора; тап или долгое нажатие переключает сообщение (рамка), шапка «Выбрано: N» с действиями «Переслать» и «Удалить», поле ввода скрыто, системный «Назад» выходит из режима. Пересылка нескольких сообщений: Dest.ForwardPicker хранит список id, ForwardPickerScreen пересылает каждый по API. Удаление: только свои сообщения (сервер deleteOwn), с подтверждением и снэкбаром, если часть выбранного удалить нельзя. Новый ui/ChatSelection.kt (SelectionTopBar, Set<String>.toggle), строки в обоих strings.xml. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
