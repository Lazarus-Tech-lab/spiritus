"""#300: в каналах нет галочек прочтения.

Android: MessageView — у постов канала галочек нет; chatListTicks — строка канала в ленте без галочек.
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
n['notes'] = (n.get('notes') or '').rstrip() + ' #300: в каналах галочек прочтения нет — ни у постов (MessageView), ни в строке канала в ленте (chatListTicks).'
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_300_channel_no_ticks', 'at': '2026-12-23 05:30:00', 'kind': 'fix',
                       'text': 'Галочки прочтения в каналах убраны — у постов и в строке канала в ленте (#300).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
