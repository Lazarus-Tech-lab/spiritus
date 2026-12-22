"""#248: при открытии клавиатуры лента вставала на начало длинного последнего сообщения.

Android: ChatScreen.scrollToBottom — scrollToPosition для элемента выше окна выравнивает его по
верху; теперь после него лента докручивается до самого низа (scrollBy до упора). Касается и
открытия клавиатуры (#71/#211), и прочих переходов вниз без анимации.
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
    ' #248: ChatScreen.scrollToBottom докручивает ленту до самого низа после scrollToPosition — '
    'у последнего сообщения выше окна виден конец, а не начало (открытие клавиатуры и др.).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_248_scroll_long_message',
    'at': '2026-12-22 23:45:00',
    'kind': 'fix',
    'text': 'При открытии клавиатуры чат показывает конец длинного последнего сообщения, а не его начало (#248).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
