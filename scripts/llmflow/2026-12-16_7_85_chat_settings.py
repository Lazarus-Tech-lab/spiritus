"""#7/#85: mute/закрепление/очистка истории + настройки уведомлений чата на одной модели."""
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

def note_in(coll, nid, text, version_key='template_version'):
    n = next(x for x in coll if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n[version_key] = int(n[version_key]) + 1
    bumped[nid] = n[version_key]
    return n

def note(nid, text):
    return note_in(d['diagrams'][0]['nodes'], nid, text)

# --- узлы архитектуры ---
note('arch_dom_chat', '#7/#85: ChatParticipant хранит mutedUntil, pinnedAt и флаги уведомлений (preview/sound/vibrate) с методами изменения.')
note('arch_repo_chat', '#7: findPinnedChatsByUserId — закреплённые чаты пользователя для верха списка.')
note('arch_repo_message', '#7: таблица pinned_messages (одно сообщение на чат), мягкая очистка истории чата и удаление его уведомлений.')
note('arch_svc_chat', '#7/#85: updateNotificationSettings, setChatPinned, pinMessage/unpinMessage, clearHistory (GROUP/CHANNEL — OWNER/ADMIN); закреплённые чаты идут первыми на первой странице списка.')
note('arch_ctrl_chat', 'PATCH /{chatId}/notifications, PUT/DELETE /{chatId}/pin, PUT/DELETE /{chatId}/pinned-messages, DELETE /{chatId}/messages (#7/#85).')
note('arch_worker_notification', '#7/#85: notification.created несёт muted (по chat_participants), демон Android подавляет системное уведомление, непрочитанное остаётся.')
note('arch_client', 'Android: меню чата (закрепить, уведомления, очистить историю), баннер закреплённого сообщения в шапке, диалог уведомлений (mute 1ч/8ч/1д/навсегда, превью/звук/вибрация), иконки закрепления и mute в списке; системное уведомление подавляется для замьюченного чата.')

# --- DTO-композиты ---
ss = d['saved_services']
note_in(ss, 'dto_chat_response', 'Полей больше: mutedUntil, pinnedAt, notifyPreview, notifySound, notifyVibrate, pinnedMessage (#7/#85).', 'version')
note_in(ss, 'dto_notification_response', 'Поле muted: у получателя выключены уведомления чата (#7/#85).', 'version')

# --- сущность ---
note_in(d['entities_diagram']['nodes'], 'entity_chat_participant', 'Поля mutedUntil, pinnedAt, notifyPreview, notifySound, notifyVibrate (#7/#85).')

# --- схема БД ---
db = d['db_schema_diagram']
t = note_in(db['nodes'], 'table_chat_participants', 'Настройки чата на пользователя (#7/#85): muted_until, pinned_at, notify_preview/sound/vibrate.')
cols = t['db_columns']
extra = [
    {'name': 'muted_until', 'type': 'timestamptz', 'primary_key': False, 'nullable': True, 'references': ''},
    {'name': 'pinned_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': True, 'references': ''},
    {'name': 'notify_preview', 'type': 'boolean', 'primary_key': False, 'nullable': False, 'references': ''},
    {'name': 'notify_sound', 'type': 'boolean', 'primary_key': False, 'nullable': False, 'references': ''},
    {'name': 'notify_vibrate', 'type': 'boolean', 'primary_key': False, 'nullable': False, 'references': ''},
]
have = {c['name'] for c in cols}
cols.extend(c for c in extra if c['name'] not in have)

new_table = {
    'id': 'table_pinned_messages', 'type': 'db_table', 'label': 'pinned_messages',
    'x': 1000.0, 'y': 250.0, 'width': 260.0, 'height': 120.0,
    'notes': '#7: закреплённое сообщение чата, одно на чат (шапка чата).',
    'desc': '', 'group_id': None, 'db_type': '', 'db_auth': '', 'queue_broker': '', 'auth_type': '',
    'endpoints': [], 'methods': [], 'sequence': '', 'component_id': '', 'template_id': '', 'template_version': 1,
    'instance_id': '', 'requires_auth': False, 'fs_path': '', 'dto_fields': [], 'http_code': '', 'dto_id': '',
    'entity_ref': '', 'db_columns': [
        {'name': 'chat_id', 'type': 'uuid', 'primary_key': True, 'nullable': False, 'references': 'chats.id'},
        {'name': 'message_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'messages.id'},
        {'name': 'pinned_by', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'users.id'},
        {'name': 'pinned_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''},
    ],
    'block_ref': '', 'action': '', 'request_dto': '', 'response_dto': '', 'error_dto': '',
    'sync_mode': True, 'async_mode': False, 'pre': [], 'post': [], 'effects': [], 'raises': [], 'step_seq': ''
}
if not any(n['id'] == 'table_pinned_messages' for n in db['nodes']):
    db['nodes'].append(new_table)
    db['edges'] += [
        {'id': 'db_fk_pinned_chat', 'source': 'table_pinned_messages', 'target': 'table_chats', 'type': 'foreign_key', 'label': 'chat_id -> chats.id', 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''},
        {'id': 'db_fk_pinned_message', 'source': 'table_pinned_messages', 'target': 'table_messages', 'type': 'foreign_key', 'label': 'message_id -> messages.id', 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''},
        {'id': 'db_fk_pinned_user', 'source': 'table_pinned_messages', 'target': 'table_users', 'type': 'foreign_key', 'label': 'pinned_by -> users.id', 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''},
    ]
    el['table_pinned_messages'] = {'element_id': 'table_pinned_messages', 'kind': 'db_table', 'expected_version': 1, 'expected_files': []}

d['changelog'].append({'id': 'changelog_7_85_chat_settings', 'at': '2026-12-16 23:00:00', 'kind': 'feature',
    'text': '#7/#85 (Backend 1.11.0, Android 1.11.4): настройки чата на пользователя в chat_participants (muted_until, pinned_at, notify_preview/sound/vibrate) и закреплённое сообщение (pinned_messages, одно на чат). API: PATCH /api/chats/{id}/notifications, PUT/DELETE /api/chats/{id}/pin, PUT/DELETE /api/chats/{id}/pinned-messages, DELETE /api/chats/{id}/messages (очистка истории). Закреплённые чаты первыми в списке, mute подавляет системные уведомления (notification.created несёт muted), Android UI: меню чата, баннер закреплённого, диалог уведомлений.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
