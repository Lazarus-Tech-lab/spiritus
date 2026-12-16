"""#49: уведомления из разных чатов — одной группой + сводное «N чатов»."""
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

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

# Android-клиент: группировка уведомлений чатов
note('arch_client', 'Android (#49): уведомления о сообщениях из разных чатов собраны в группу spiritus_messages (setGroup у каждого уведомления чата) со сводным «Чатов: N» и раскрытием по чатам (InboxStyle, звук только у дочерних — GROUP_ALERT_CHILDREN); сводное перестраивается после каждого нового уведомления и снимается, когда не осталось ни одного (в т.ч. при открытии чата, MainViewModel.setOpenChat).')

d['changelog'].append({'id': 'changelog_49_notification_group', 'at': '2026-12-16 14:00:00', 'kind': 'feature',
    'text': '#49: уведомления о сообщениях из разных чатов — одной группой (GROUP_KEY spiritus_messages) со сводным «Чатов: N» (InboxStyle с заголовками чатов, раскрытие по чатам, звук только у дочерних); MessageNotificationGroup.refreshSummary перестраивает сводное после notify и при открытии чата, пустая группа — сводное снимается. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])