"""#313 (часть 1): индексы под запросы из аудита и проверка миграций в настоящем PostgreSQL (scripts/pgcheck, CI)."""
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
n = next((x for x in nodes if x['id'] == 'arch_db'), None)
if n is not None:
    n['notes'] = (n.get('notes') or '').rstrip() + (' #313: индексы V20261224_3 — users(lower(username) text_pattern_ops), chats(updated_at desc, id), '
                  'sticker_packs(owner_id), sticker_packs(is_public, updated_at desc), notifications(created_at), notifications(chat_id). '
                  'Все миграции проверяются во встроенном PostgreSQL 16 (scripts/pgcheck, шаг CI).')
    n['template_version'] = int(n.get('template_version') or 1) + 1
    if 'arch_db' in el: el['arch_db']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_audit_indexes', 'at': '2026-12-24 04:00:00', 'kind': 'perf',
                       'text': 'Индексы под частые запросы (поиск по нику, список чатов, паки, очистка уведомлений); миграции проверяются в настоящем PostgreSQL в CI (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_db', n and n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
