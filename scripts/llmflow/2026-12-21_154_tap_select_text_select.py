"""#154: Тап по сообщению подсвечивает его и открывает панель действий (#154); повторное долгое нажатие включает выделение текста"""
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

note('arch_client', '#154/#155: тап по сообщению подсвечивает его и открывает панель действий (одиночное выделение: реакции, ответ, переслать…); повторное долгое нажатие на единственном выбранном сообщении включает выделение текста внутри пузыря (SelectionContainer через SelectableBody, ChatScreen.textSelectId).')

d['changelog'].append({
    'id': 'changelog_154_tap_select_text_select',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Тап по сообщению подсвечивает его и открывает панель действий (#154); повторное долгое нажатие включает выделение текста внутри сообщения (#155).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
