"""#163: Сетка для 2+ фото в сообщении, как в Telegram (#163)."""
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

note('arch_client', '#163: несколько фото в сообщении рисуются сеткой — core/ImageGridLayout.kt (imageGridRows: 2→[2], 3→[1,2], 4→[2,2], 5→[2,3], далее по 3) и ui/ChatImageGrid.kt (ImageGrid: квадратные ячейки с миниатюрами, верхняя одиночная 16:10, тап открывает просмотр); остальные вложения идут следом.')

d['changelog'].append({
    'id': 'changelog_163_image_grid',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Сетка для 2+ фото в сообщении, как в Telegram (#163).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
