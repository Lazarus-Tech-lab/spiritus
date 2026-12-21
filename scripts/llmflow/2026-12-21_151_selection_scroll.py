"""#151: Выделение сообщения и свайп-реплай больше не опускают чат вниз (#151): автоскролл к последнему сообщению по сжатию вьюпо"""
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

note('arch_client', '#151: автоскролл ленты вниз при открытии клавиатуры срабатывает только когда вьюпорт сжался не менее чем на 120 dp (раньше — при любом изменении высоты ниже порога экрана), поэтому выделение сообщений и панель ответа больше не сбрасывают позицию; в режиме выделения автоскролл отключён.')

d['changelog'].append({
    'id': 'changelog_151_selection_scroll',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Выделение сообщения и свайп-реплай больше не опускают чат вниз (#151): автоскролл к последнему сообщению по сжатию вьюпорта теперь требует сжатия от 120 dp (клавиатура), а не любого изменения высоты (шапка выделения, панель ответа).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
