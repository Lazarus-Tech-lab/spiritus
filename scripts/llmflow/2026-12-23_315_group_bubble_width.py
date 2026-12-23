"""#315: в группах пузыри собеседников сжимались до ширины имени (регрессия #286).

Android: текстовый блок пузыря снова WRAP_CONTENT (LinearLayout с WRAP не учитывает MATCH_PARENT-детей —
ширину задавало имя отправителя); растягивает его до ширины пузыря BubbleColumn после измерения —
время и галочки остаются у правого края. Снимок ChatSnapshotTest.group.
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
    ' #315: пузырь — BubbleColumn: ширина по самому широкому ребёнку, текст со временем дотягивается до неё '
    '(вместо MATCH_PARENT, из-за которого в группах пузырь сжимался до имени отправителя).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_315_group_bubble_width', 'at': '2026-12-23 10:00:00', 'kind': 'fix',
                       'text': 'В групповых чатах сообщения собеседников снова нормальной ширины (#315, регрессия 1.27.0).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
