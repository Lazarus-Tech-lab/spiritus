"""#349: Чат с непрочитанными, в том числе по нажатию на уведомление, открывается с первого непрочитанного сообщения (#349)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#349: чат с непрочитанными (в т.ч. из уведомления) открывается на первом непрочитанном — граница по своей lastReadAt из свежих сведений о чате (ParticipantResponse.lastReadAt), пока их нет — экран не отмечает прочтение по кэшу; иначе — сохранённая позиция или низ."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_349_open_first_unread', 'at': '2026-12-23 23:20:00', 'kind': 'feature',
                       'text': "Чат с непрочитанными, в том числе по нажатию на уведомление, открывается с первого непрочитанного сообщения (#349)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
