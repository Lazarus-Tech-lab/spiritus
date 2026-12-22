"""#292: планшет — разделы «Профиль» и «Настройки» без списка чатов.

Android: TabletShell.renderSection прячет колонку списка вне раздела «Чаты»; PaneScreen кладёт раздел
в CenteredColumn (≤ 720 dp по центру, боковые отступы 24 dp). StartupTest при -Psnapshots=1 снимает
разделы планшета.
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
    ' #292: планшет — список чатов только в разделе «Чаты» (TabletShell.renderSection), профиль и настройки — '
    'колонкой по центру ≤ 720 dp с отступами (CenteredColumn в PaneScreen).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_292_tablet_sections',
    'at': '2026-12-23 03:30:00',
    'kind': 'fix',
    'text': 'На планшете в «Профиле» и «Настройках» список чатов скрывается, разделы — колонкой по центру с отступами (#292).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
