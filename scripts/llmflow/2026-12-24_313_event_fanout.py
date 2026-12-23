"""#313 (часть 10, P1 #14): фан-аут событий — id участников проекцией, без подписчиков — без запроса."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_svc_notification')
n['notes'] = (n.get('notes') or '').rstrip() + (' #313: ChatEventService — участники чата проекцией select p.userId (без entity), '
    'при отсутствии SSE-подписок на узле (EventStreamService.hasSubscribers) — без запроса в БД.')
n['template_version'] = int(n.get('template_version') or 1) + 1
if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_event_fanout', 'at': '2026-12-24 08:30:00', 'kind': 'perf',
                       'text': '«Печатает…», прочтения и правки рассылаются с меньшей нагрузкой на базу в больших чатах (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_svc_notification', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
