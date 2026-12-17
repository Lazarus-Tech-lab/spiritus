"""#47: правка «О себе» по тапу на экране профиля (диалог статуса) и Enter=применить в однострочных полях."""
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
n['notes'] = ((n.get('notes') or '').rstrip() + ' #47: на экране профиля тап по строке «О себе» открывает диалог правки статуса (AlertDialog с полем, ImeAction.Done = применить и скрыть клавиатуру, PATCH /api/users/me без имени, Toast «Профиль сохранён»); в поле «Имя» экрана правки Enter тоже применяет и скрывает клавиатуру, многострочный «Статус» не тронут (Enter = перенос).').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_47_profile_tap_edit', 'at': '2026-12-17 05:40:00', 'kind': 'feat',
    'text': 'Android (#47): правка «О себе» по тапу на экране профиля — ProfileInfoRow стала кликабельной, новый диалог статуса (сохранение через updateMe без имени, ошибка под полем); ImeAction.Done в поле «Имя» экрана правки применяет значение и скрывает клавиатуру; тест MainNavTest.backFromEditProfileKeepsProfileTab подтверждает возврат из правки на вкладку «Профиль».'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])