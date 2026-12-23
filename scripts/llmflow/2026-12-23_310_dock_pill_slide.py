"""#310: резкая смена таблетки активной вкладки в докбаре.

Android: HomeScreen — общая таблетка (indicator) за пунктами, переезжает между вкладками (320 мс) и следует за
пальцем при ведении по докбару (DockFrame), отпускание — ближайшая вкладка.
"""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (' #310: таблетка активной вкладки докбара — одна общая, плавно переезжает '
              'при смене вкладки и следует за пальцем при ведении по панели (отпускание — ближайшая вкладка).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_310_dock_pill_slide', 'at': '2026-12-23 17:40:00', 'kind': 'feature',
                       'text': 'Таблетка вкладки в нижней панели плавно переезжает — по нажатию и при ведении пальцем по панели (#310).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
