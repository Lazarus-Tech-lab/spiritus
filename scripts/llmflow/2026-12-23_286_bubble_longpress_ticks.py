"""#286: удержание пузыря и галочка прочтения.

Android: text.body.setOnLongClickListener(null) делал текст long-clickable и он забирал касание —
удержание по тексту пузыря не работало; теперь текст не кликабелен, удержание по цитате, имени и
медиа (BubbleEnv.onLongClick → MessageView.longPress) открывает меню сообщения. BubbleTextLayout
занимает всю ширину пузыря — время и галочки прижаты к правому краю.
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
    ' #286: удержание пузыря — по тексту, цитате, имени и медиа (MessageView.longPress, BubbleEnv.onLongClick); '
    'время и галочки прижаты к правому краю пузыря (BubbleTextLayout на всю ширину).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_286_bubble_longpress_ticks',
    'at': '2026-12-23 02:00:00',
    'kind': 'fix',
    'text': 'Удержание по самому сообщению (тексту, цитате, медиа) открывает меню; время и галочка прочтения — у правого края пузыря (#286).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
