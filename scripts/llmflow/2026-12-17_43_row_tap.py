"""#43: зона нажатия и подсветка сообщения — вся строка чата (MessageBubble)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
n = nodes['arch_client']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #43: зона нажатия и подсветка сообщения покрывают всю строку чата — combinedClickable(onClick/onLongClick/onDoubleClick) и background(highlighted/selected, alpha 0.10, на всю ширину без скругления) висят на внешнем Box строки в ui/ChatBubbles.kt MessageBubble, а не на Surface пузыря; у Surface остаются только shape/color; внутренние кнопки (play голосового/видео, тап стикера, чипы реакций, упоминания) сохраняют приоритет над модификатором строки; свайп-для-ответа (SwipeToReply) и мультивыбор (#10) работают как раньше.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_43_row_tap_zone', 'at': '2026-12-17 05:30:00', 'kind': 'feature',
    'text': 'Android (#43): долгий тап (меню), двойной тап (быстрая реакция) и переключение выделения в мультивыборе срабатывают в любой точке строки сообщения, включая пустое место рядом с пузырём (у стикеров/кружков — раньше только по самому стикеру); подсветка перехода к сообщению и выделения покрыла всю ширину строки (primary alpha 0.10, без скругления) вместо рамки на пузыре. Обработчики перенесены с Surface на внешний Box строки в ui/ChatBubbles.kt; кнопки внутри пузыря, свайп-для-ответа и прокрутка ленты не изменены.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])