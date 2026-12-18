"""#71: автоскролл ленты чата к последнему сообщению при открытии клавиатуры (IME).

Android 1.12.1 (versionCode 25). Клиентский фикс: insets цепочка была исправна (enableEdgeToEdge +
imePadding в ChatScreens), но автопрокрутка срабатывала только на новые id сообщений — при появлении
IME вьюпорт сжимался, а позиция скролла оставалась, и последние сообщения уходили под клавиатуру.
Фикс поднимает индикатор видимости IME на уровень listState и добавляет LaunchedEffect(isImeVisible),
который скроллит к displayMessages.lastIndex при показе клавиатуры; заодно убирает дублирование
инлайн-детекции imeVisible у закрытия эмодзи-панели. Бэкенд не менялся.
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
bumped = {}

n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
add = ('Клавиатура и скролл (#71): при появлении IME лента чата автоматически прокручивается к последнему '
       'сообщению (LaunchedEffect по isImeVisible от WindowInsets.ime), а не только на новые id сообщений — '
       'иначе вьюпорт сжимался, а позиция скролла оставалась, и последние сообщения оказывались под клавиатурой. '
       'Поднятый индикатор isImeVisible переиспользуется для закрытия эмодзи-панели.')
n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + add).strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_71_ime_scroll_to_last', 'at': '2026-12-18 11:46:21', 'kind': 'fix',
    'text': 'Android 1.12.1 (#71): при открытии клавиатуры лента чата прокручивается к последнему сообщению — раньше IME сжимал вьюпорт, но скролл оставался на месте и последние сообщения уходили под клавиатуру; автопрокрутка теперь по изменению видимости IME, а не только по новым id сообщений. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])