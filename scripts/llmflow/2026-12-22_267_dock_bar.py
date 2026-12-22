"""#267: нижняя панель («докбар») телефона.

Android: HomeScreen — плавающая карточка (скругление 28 dp, тень, отступы от краёв), «таблетка»
активного пункта охватывает иконку и подпись, волна нажатия — внутри таблетки, без квадратной
подложки на всю ширину пункта. StartupTest при -Psnapshots=1 сохраняет снимок главного экрана.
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
    ' #267: нижняя панель телефона — плавающая карточка (скругление 28 dp, тень, отступы), таблетка '
    'активного пункта охватывает иконку и подпись, волна нажатия внутри таблетки (без квадратной подложки).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_267_dock_bar',
    'at': '2026-12-23 00:45:00',
    'kind': 'feat',
    'text': 'Нижняя панель «Чаты / Профиль / Настройки» — плавающая, выделение охватывает иконку и подпись, '
            'без квадратной подсветки при нажатии (#267).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
