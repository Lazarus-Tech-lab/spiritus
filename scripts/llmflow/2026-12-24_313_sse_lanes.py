"""#313 (часть 2, P0 #3): SSE-отправка в полосах вне потока консьюмера, prefetch 50, JSON один раз на событие."""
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
target = next((x for x in nodes if x['id'] in ('arch_notification', 'arch_svc_notification', 'arch_notif', 'arch_sse')), None)
if target is None:
    target = next((x for x in nodes if 'notification' in x['id']), None)
if target is not None:
    target['notes'] = (target.get('notes') or '').rstrip() + (' #313: EventStreamService шлёт SSE не из потока консьюмера RabbitMQ, а в полосах '
        '(spiritus.sse.lanes=8 однопоточных исполнителей, подписка закреплена за полосой — порядок сохраняется, медленный клиент тормозит '
        'только свою полосу; очередь полосы 5000, переполнение — отброс с логом); JSON события — один раз; prefetch консьюмера 50 '
        '(RabbitConfig; блок spring.listener в yaml не действовал — убран).')
    target['template_version'] = int(target.get('template_version') or 1) + 1
    if target['id'] in el: el[target['id']]['expected_version'] = target['template_version']
d['changelog'].append({'id': 'changelog_313_sse_lanes', 'at': '2026-12-24 04:30:00', 'kind': 'perf',
                       'text': 'Реалтайм: медленный клиент больше не останавливает доставку событий остальным (SSE в отдельных потоках) (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('node', target and target['id'], 'spec', m['intent']['project_info']['spec_version'])
