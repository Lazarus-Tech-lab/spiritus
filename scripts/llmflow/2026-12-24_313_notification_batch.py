"""#313 (часть 3, P0 #2): уведомления о новом сообщении — дедуп, сохранение и упоминания пачкой, SSE/push после коммита."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']
n = next(x for x in nodes if x['id'] == 'arch_svc_notification')
n['notes'] = (n.get('notes') or '').rstrip() + (' #313: onMessageCreated — дедуп одним запросом (recipientIdsByMessageId), saveAll (гонка — по одному), '
    'упоминания одним запросом (mentionedUserIds), SSE и push — после коммита (раньше 2–3 запроса на получателя и сеть внутри транзакции).')
n['template_version'] = int(n.get('template_version') or 1) + 1
if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_notification_batch', 'at': '2026-12-24 05:00:00', 'kind': 'perf',
                       'text': 'Уведомления о новом сообщении создаются пачкой, а отправка — после сохранения: большие группы больше не нагружают базу (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_svc_notification', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
