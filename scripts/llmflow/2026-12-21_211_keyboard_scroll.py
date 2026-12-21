"""#211: Исправлена регрессия #151: при открытии клавиатуры лента снова прокручивается вниз; добавлена настройка, по умолчанию вк"""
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
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client', '#211: прокрутка к последнему сообщению при открытии клавиатуры снова работает — сжатие ленты сравнивается с её высотой без клавиатуры (максимум за сессию экрана), а не с прошлым кадром (анимация IME сжимает вьюпорт мелкими шагами, порог 120 dp не достигался после #151); пока лента сжимается за порогом — scrollToItem(last). Настройка «Прокручивать вниз при открытии клавиатуры» (SettingsStore.scrollOnKeyboard, по умолчанию вкл.).')

d['changelog'].append({
    'id': 'changelog_211_keyboard_scroll',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Исправлена регрессия #151: при открытии клавиатуры лента снова прокручивается вниз; добавлена настройка, по умолчанию включено (#211).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
