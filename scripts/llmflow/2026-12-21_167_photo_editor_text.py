"""#167: Редактор фото: надписи на картинке — добавить, сдвинуть, изменить размер, цвет, подложку, удалить (#167)."""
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

note('arch_client', '#167: редактор фото — режим «Текст»: тап по фото добавляет надпись в точке (диалог ввода, до 4 строк), тап по надписи выделяет (пунктирная рамка), повторный тап — правка, перетаскивание — сдвиг; у выделенной — размер (слайдер), цвет (палитра кисти), подложка, удаление. Надписи рисуются одним android.graphics.Paint на экране и при экспорте (позиция совпадает), при повороте центр поворачивается, надпись остаётся горизонтальной. PhotoEditLogic.hitTop/moveCenter.')

d['changelog'].append({
    'id': 'changelog_167_photo_editor_text',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Редактор фото: надписи на картинке — добавить, сдвинуть, изменить размер, цвет, подложку, удалить (#167).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
