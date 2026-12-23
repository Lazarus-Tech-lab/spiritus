"""#307: лист вложений не закрывался свайпом вниз (мерцание выбора — уже #321).

Android: kit SheetDragFrame — все нижние листы (Sheet) закрываются свайпом вниз, если содержимое под пальцем у верха.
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
n['notes'] = (n.get('notes') or '').rstrip() + (' #307: нижние листы (kit Sheet, в т.ч. вложения) закрываются свайпом вниз — '
              'SheetDragFrame, жест перехватывается, только если содержимое под пальцем у верха; ¼ высоты или бросок.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_307_sheet_swipe_down', 'at': '2026-12-23 17:20:00', 'kind': 'fix',
                       'text': 'Лист вложений и другие нижние листы закрываются свайпом вниз (#307).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
