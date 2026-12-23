"""#313 (часть 11, P1 #12): кэш клиента для вложений и стикеров (Cache-Control, ETag, 304)."""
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
    'arch_svc_attachment': ' #313: GET /api/attachments/{id}/content — ETag (id-вариант-размер), If-None-Match → 304 (без Range); Cache-Control private: явный variant — max-age 30 дней, без variant — no-cache (превью может дозреть).',
    'arch_svc_stickerpack': ' #313: GET …/stickers/{id}/content — Cache-Control private, max-age 30 дней (файл по id не меняется).',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_313_http_cache', 'at': '2026-12-24 09:30:00', 'kind': 'perf',
                       'text': 'Файлы и стикеры кэшируются браузером: повторно не скачиваются (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
