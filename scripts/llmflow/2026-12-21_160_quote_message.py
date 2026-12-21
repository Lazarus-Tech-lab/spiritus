"""#160: Действие «Цитировать» для чужого сообщения: ответ + цитата в поле ввода (#160, часть)."""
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

note('arch_client', '#160 (часть): действие «Цитировать» для чужого сообщения в панели действий (MessageAction.QUOTE): ответ на сообщение (replyTo — тап по цитате ответа ведёт к сообщению и подсвечивает его) + текст сообщения до 400 символов в поле ввода как «> » (core/MessageQuote). Цитирование части текста через выделение и подсветка именно цитируемого фрагмента не сделаны.')

d['changelog'].append({
    'id': 'changelog_160_quote_message',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Действие «Цитировать» для чужого сообщения: ответ + цитата в поле ввода (#160, часть).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
