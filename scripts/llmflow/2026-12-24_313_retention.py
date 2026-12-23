"""#313 (часть 12, P1 #11): RetentionJob — ключи идемпотентности, мёртвые сессии, брошенные дозагрузки."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
notes = {
    'arch_svc_attachment': ' #313: purgeStaleUploads — брошенные дозагрузки (upload_sessions не обновлялись сутки) удаляются с временными файлами, порциями по 200 (RetentionJob).',
    'arch_svc_auth': ' #313: RetentionJob удаляет сессии устройств, истёкшие или отозванные более 30 дней назад (отсутствующая сессия и так неактивна).',
    'arch_svc_message': ' #313: RetentionJob удаляет ключи идемпотентности очереди исходящих (message_send_dedup) старше 30 дней.',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_313_retention', 'at': '2026-12-24 10:00:00', 'kind': 'perf',
                       'text': 'Сервер сам чистит устаревшие служебные записи и брошенные загрузки файлов (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
