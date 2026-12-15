"""Backend 1.2.0 (waveform, heartbeat 60 c) + Android 1.3.0 (этапы 2–3 ROADMAP) — отражение в spiritus.llmflow."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
db = {n['id']: n for n in d['db_schema_diagram']['nodes']}
bumped = {}
def bump(n):
    n['template_version'] = int(n['template_version']) + 1
    bumped[n['id']] = n['template_version']
def add_note(n, text):
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()

WF = 'waveform — форма волны голосового: base64 от 1..100 байт громкости 0..255, только для VOICE (иначе 400); у SECRET-голосовых клиент её не отправляет.'
n = nodes['arch_dom_attachment']; add_note(n, WF); bump(n)
n = nodes['arch_repo_attachment']; add_note(n, 'Колонка waveform (V6) маппится в обе стороны.'); bump(n)
n = nodes['arch_svc_attachment']
for m in n['methods']:
    if m['name'] == 'upload':
        m['description'] = m['description'].rstrip() + ' Необязательный waveform (только VOICE, base64 ≤100 байт) проверяется до записи файла и сохраняется в Attachment.'
bump(n)
n = nodes['arch_ctrl_attachment']
for ep in n.get('endpoints') or []:
    if isinstance(ep, dict) and ep.get('path') == '/api/attachments' and ep.get('method') == 'POST':
        for key in ('description', 'summary', 'desc'):
            if key in ep:
                ep[key] = ep[key].rstrip() + '; waveform (base64, только VOICE)'
                break
add_note(n, 'POST /api/attachments принимает необязательный waveform.')
bump(n)
t = db['table_attachments']
t['db_columns'].append({'name': 'waveform', 'type': 'varchar(255)', 'primary_key': False, 'nullable': True, 'references': ''})
add_note(t, 'waveform (V6, 1.2.0) — base64 формы волны голосового, только VOICE.')
bump(t)
e = [x for x in d['entities'] if x['id'] == 'entity_attachment'][0]
e['fields'].append({'name': 'waveform', 'type': 'String'})
dto = [c for c in d['saved_services'] if c['id'] == 'dto_attachment_response'][0]
dto['props']['dto_fields'].append('Attachment.waveform')
dto['props']['notes'] = dto['props']['notes'].rstrip() + ' waveform — форма волны голосового (base64, ≤100 точек), null для остальных видов.'
dto['version'] += 1
n = nodes['arch_svc_events']
add_note(n, 'Heartbeat раз в 60 с (было 30): реже будит радио телефона; presence TTL 150 с.')
bump(n)
n = nodes['arch_cache']; add_note(n, 'presence:{userId} TTL 150 с (heartbeat SSE 60 с).'); bump(n)
n = nodes['arch_client']
add_note(n, ('Android 1.3.0 (ROADMAP этапы 2–3): поле ввода как в Telegram (эмодзи/стикеры слева, скрепка справа, '
             'отправка ⇄ запись), вставка картинок из буфера и с клавиатуры, «Поделиться» в Spiritus, живая волна записи '
             'с отправкой waveform, своя галерея вложений с камерой, сжатие фото, просмотрщик с зумом и сохранением, '
             'тап по шапке → профиль/инфо, разрешения только в момент использования (уведомления — после входа), '
             'без запроса оптимизации батареи при старте; SSE-переподключение с джиттером.'))
bump(n)
d['changelog'].append({
    'id': 'changelog_v1_2_0_android_1_3_0',
    'at': '2026-12-15 18:00:00',
    'kind': 'feature',
    'text': ('Бэкенд 1.2.0: Attachment.waveform (миграция V6, POST /api/attachments?waveform, AttachmentResponse.waveform), '
             'heartbeat SSE 60 с, presence TTL 150 с. Android 1.3.0: этапы 2–3 ROADMAP без контактов (поле ввода, медиа, '
             'голосовые, шапка, разрешения по запросу, батарея).')
})
save(LF, d)
m = load(MF)
for k, v in bumped.items():
    m['intent']['elements'][k]['expected_version'] = v
m['intent']['elements']['dto_attachment_response']['expected_version'] = dto['version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'dto', dto['version'], 'spec', m['intent']['project_info']['spec_version'])
