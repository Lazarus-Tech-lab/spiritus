"""#257: рывок при переключении панели эмодзи и клавиатуры.

Android: kit/Insets.imeSmoothPadding — нижний отступ следует за клавиатурой покадрово
(WindowInsetsAnimationCompat) и вычитает место своей панели (max(навигация, IME − панель));
ChatScreen: клавиатура → панель — панель сразу высотой клавиатуры, та уезжает под неё;
панель → клавиатура (кнопка или тап в поле) — панель держит место, пока клавиатура не выедет
целиком (closePanelForKeyboard/finishPanelClose, запасной выход 700 мс).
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
    ' #257: панель эмодзи ⇄ клавиатура без рывка — kit imeSmoothPadding (нижний отступ покадрово за IME, '
    'минус место панели); панель держит место, пока клавиатура выезжает/уезжает (ChatScreen.closePanelForKeyboard).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_257_keyboard_panel_anim',
    'at': '2026-12-23 04:30:00',
    'kind': 'fix',
    'text': 'Переключение панели эмодзи и клавиатуры — плавное, поле ввода не прыгает (#257).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
