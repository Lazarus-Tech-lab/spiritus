"""#84 (этап 3): resumable-загрузка файлов частями на бэкенде и в Android-клиенте."""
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

def bump(coll, nid, text, vk='template_version'):
    n = next(x for x in coll if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n[vk] = int(n[vk]) + 1
    bumped[nid] = n[vk]

def node(nid, text):
    bump(d['diagrams'][0]['nodes'], nid, text)

node('arch_ctrl_attachment', 'POST/GET/PUT/DELETE /api/attachments/uploads (#84): старт, состояние, чанк по offset, complete, отмена.')
node('arch_svc_attachment', '#84: startUpload/appendChunk/completeUpload/cancelUpload/getUpload — чанки копятся во временном файле (spiritus.upload.tmp-dir), при complete файл уходит в FileStorage и создаётся вложение; размер проверяется по админ-лимиту на старте и в complete.')
node('arch_repo_attachment', '#84: порт UploadSessionRepository + JPA upload_sessions (received_size = смещение докачки).')
node('arch_client', 'Android (#84): кружки и крупные файлы отправляются из кэша частями по 512 КБ (RandomAccessFile, ретрай чанка, продолжение с серверного receivedSize, отмена при ошибке); на старом сервере без /uploads (404/405) — фолбэк на одиночную загрузку.')

db = d['db_schema_diagram']
if not any(n['id'] == 'table_upload_sessions' for n in db['nodes']):
    db['nodes'].append({
        'id': 'table_upload_sessions', 'type': 'db_table', 'label': 'upload_sessions',
        'x': 1000.0, 'y': 360.0, 'width': 260.0, 'height': 160.0,
        'notes': '#84: сессии дозагрузки файла частями (временный файл на диске до complete).',
        'desc': '', 'group_id': None, 'db_type': '', 'db_auth': '', 'queue_broker': '', 'auth_type': '',
        'endpoints': [], 'methods': [], 'sequence': '', 'component_id': '', 'template_id': '', 'template_version': 1,
        'instance_id': '', 'requires_auth': False, 'fs_path': '', 'dto_fields': [], 'http_code': '', 'dto_id': '',
        'entity_ref': '', 'db_columns': [
            {'name': 'id', 'type': 'uuid', 'primary_key': True, 'nullable': False, 'references': ''},
            {'name': 'user_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'users.id'},
            {'name': 'file_name', 'type': 'varchar(255)', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'content_type', 'type': 'varchar(128)', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'kind', 'type': 'varchar(24)', 'primary_key': False, 'nullable': True, 'references': ''},
            {'name': 'duration_sec', 'type': 'integer', 'primary_key': False, 'nullable': True, 'references': ''},
            {'name': 'waveform', 'type': 'varchar(255)', 'primary_key': False, 'nullable': True, 'references': ''},
            {'name': 'total_size', 'type': 'bigint', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'received_size', 'type': 'bigint', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'temp_file', 'type': 'varchar(512)', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'status', 'type': 'varchar(16)', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'created_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''},
            {'name': 'updated_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''},
        ],
        'block_ref': '', 'action': '', 'request_dto': '', 'response_dto': '', 'error_dto': '',
        'sync_mode': True, 'async_mode': False, 'pre': [], 'post': [], 'effects': [], 'raises': [], 'step_seq': ''
    })
    db['edges'].append({'id': 'db_fk_upload_user', 'source': 'table_upload_sessions', 'target': 'table_users',
                        'type': 'foreign_key', 'label': 'user_id -> users.id', 'sequence': '', 'cardinality': '',
                        'branch_kind': '', 'compensates_step': ''})
    el['table_upload_sessions'] = {'element_id': 'table_upload_sessions', 'kind': 'db_table', 'expected_version': 1, 'expected_files': []}

d['changelog'].append({'id': 'changelog_84_chunked_upload', 'at': '2026-12-17 08:30:00', 'kind': 'feature',
    'text': 'Backend 1.13.0 + Android 1.11.8 (#84, этап 3): resumable-загрузка файлов частями. upload_sessions (V13) хранит метаданные и received_size; чанки копятся во временном файле (spiritus.upload.tmp-dir), при complete файл уходит в FileStorage и создаётся обычное вложение. API: POST /api/attachments/uploads, GET/PUT/DELETE /api/attachments/uploads/{id} (PUT ?offset=), POST …/complete. Android: отправка кружков/крупных файлов из кэша чанками по 512 КБ с ретраем и продолжением с серверного receivedSize, фолбэк на одиночную загрузку для старых серверов (404/405).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
