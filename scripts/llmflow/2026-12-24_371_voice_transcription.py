"""#371: расшифровка голосовых через OpenAI-совместимый сервис (TRANSCRIBE_API_URL), очередь, кнопка «→A»."""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']; edges = d['diagrams'][0]['edges']
node = lambda i: next(x for x in nodes if x['id'] == i)
def bump(i, note):
    n = node(i); n['notes'] = (n.get('notes') or '').rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1; el[i]['expected_version'] = n['template_version']; return n
def add_edge(i, s_, t, label):
    if not any(e['id'] == i for e in edges):
        edges.append({'id': i, 'source': s_, 'target': t, 'type': 'dependency', 'label': label, 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''})
if not any(x['id'] == 'arch_svc_transcription' for x in nodes):
    n = copy.deepcopy(node('arch_svc_user'))
    n.update(id='arch_svc_transcription', label='TranscriptionService', x=2060.0, y=980.0, template_version=1, endpoints=[], methods=[],
             notes='#371: расшифровка голосовых/кружков через TranscriberPort (OpenAiTranscriber: POST {TRANSCRIBE_API_URL}/audio/transcriptions, '
                   'multipart file+model[+language], Bearer TRANSCRIBE_API_KEY). Очередь — один поток; одна расшифровка на вложение '
                   '(voice_transcriptions: PENDING/DONE/FAILED), общая для участников; SECRET — 400; готово/сбой — message.updated. '
                   'prefetch — батч на страницу (AttachmentResponse.transcription). URL пуст — функции нет (GET /api/features).')
    nodes.append(n)
    el['arch_svc_transcription'] = {'element_id': 'arch_svc_transcription', 'kind': 'service', 'expected_version': 1, 'expected_files': []}
add_edge('arch_e_svctr_db', 'arch_svc_transcription', 'arch_db', 'voice_transcriptions (JPA)')
ctrl = next((x['id'] for x in nodes if x['id'] in ('arch_ctrl_attachment', 'arch_ctrl_attachments')), 'arch_ctrl_message')
add_edge('arch_e_ctrlatt_svctr', ctrl, 'arch_svc_transcription', 'расшифровка (#371)')
bump(ctrl, '#371: POST /api/attachments/{id}/transcription → {status, text}; GET /api/features (без токена) → {transcription}.')
n = bump('arch_client', '#371: «→A» на голосовом (если сервер умеет, не в SECRET): запрос расшифровки, пульсация в очереди, текст под волной '
         '(раскрыть/свернуть, TranscriptState), сбой — подсказка повторить; MainViewModel.transcriptionEnabled из /api/features.')
s = d['db_schema_diagram']
if not any(x['id'] == 'table_voice_transcriptions' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda nm, ty, nl=False, ref='', pk=False: {'name': nm, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
    t.update(id='table_voice_transcriptions', label='voice_transcriptions', x=3700.0, y=40.0, entity_ref='', template_version=1,
             notes='#371: расшифровка голосового (PK attachment_id), status PENDING|DONE|FAILED.',
             db_columns=[col('attachment_id', 'uuid', ref='attachments.id', pk=True), col('status', 'varchar(16)'), col('text', 'text', True), col('updated_at', 'timestamptz')])
    s['nodes'].append(t)
d['changelog'].append({'id': 'changelog_371_voice_transcription', 'at': '2026-12-24 03:30:00', 'kind': 'feature',
                       'text': 'Расшифровка голосовых: кнопка «→A», если на сервере задан адрес сервиса распознавания (TRANSCRIBE_API_URL); запросы — в очереди (#371).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'], ctrl)
