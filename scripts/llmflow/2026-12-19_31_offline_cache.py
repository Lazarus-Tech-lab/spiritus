"""#31 (B8): офлайн-кэш и очередь исходящих — идемпотентность на бэкенде + outbox на Android.

Бэкенд (без смены версий): POST messages принимает clientNonce — ключ идемпотентности для
повторов из офлайн-очереди клиента. Ключ хранится в новой таблице message_send_dedup
(миграция V20261219_1__message_send_dedup.sql, unique (sender_id, chat_id, client_nonce)):
повтор с тем же ключом возвращает уже созданное сообщение, дубль не создаётся. Поле nonce
в messages не трогаем — это крипто-IV для SECRET.

Android: ChatRepository поверх ApiClient+Room (cache-first: чаты, лента, шапка чата,
профили из таблицы users) и очередь исходящих outbox — сжатие и шифрование SECRET при
постановке, копирование чужих content:// в filesDir/outbox, немедленный flush при наличии
сети, иначе WorkManager (CONNECTED + exponential backoff). Статусы pending/sending/error
живут в Room и переживают рестарт; ретрай и удаление — из пузыря строки очереди.
«Очистить кэш» outbox не трогает. Версии не менялись.
"""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped, created = {}, {}

# --- Таблица message_send_dedup (по образцу post_comment_reads) ---
db = d['db_schema_diagram']
tpl = next(x for x in db['nodes'] if x['id'] == 'table_post_comment_reads')
t = copy.deepcopy(tpl)
t.update({'id': 'table_message_send_dedup', 'label': 'message_send_dedup', 'x': 1300.0, 'y': 900.0,
          'height': 194.0, 'template_version': 1, 'entity_ref': 'entity_message_send_dedup',
          'notes': 'Ключ идемпотентности очереди исходящих (#31): клиент генерирует clientNonce при '
                   'постановке в очередь, повтор (таймаут/обрыв сети) возвращает уже созданное сообщение '
                   'вместо дубля. unique (sender_id, chat_id, client_nonce); message_id — CASCADE от '
                   'messages. nonce в messages не используется — это крипто-IV для SECRET.',
          'db_columns': [
              {'name': 'id', 'type': 'uuid', 'primary_key': True, 'nullable': False, 'references': ''},
              {'name': 'sender_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'users.id'},
              {'name': 'chat_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'chats.id (ON DELETE CASCADE)'},
              {'name': 'client_nonce', 'type': 'text', 'primary_key': False, 'nullable': False, 'references': ''},
              {'name': 'message_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'messages.id (ON DELETE CASCADE)'},
              {'name': 'created_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''},
          ]})
db['nodes'].append(t)
created['table_message_send_dedup'] = 1

for eid, src, tgt, label in [
    ('db_fk_dedup_message', 'table_message_send_dedup', 'table_messages', 'message_id -> messages.id'),
    ('db_fk_dedup_chat', 'table_message_send_dedup', 'table_chats', 'chat_id -> chats.id'),
    ('db_fk_dedup_sender', 'table_message_send_dedup', 'table_users', 'sender_id -> users.id'),
]:
    db['edges'].append({'id': eid, 'source': src, 'target': tgt, 'type': 'foreign_key', 'label': label,
                        'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''})

# --- Сущность MessageSendDedup (по образцу PostCommentRead) ---
etpl = next(x for x in d['entities'] if x['id'] == 'entity_post_comment_read')
e = copy.deepcopy(etpl)
e.update({'id': 'entity_message_send_dedup', 'name': 'MessageSendDedup', 'fields': [
    {'name': 'id', 'type': 'UUID'},
    {'name': 'senderId', 'type': 'UUID'},
    {'name': 'chatId', 'type': 'UUID'},
    {'name': 'clientNonce', 'type': 'String'},
    {'name': 'messageId', 'type': 'UUID'},
    {'name': 'createdAt', 'type': 'Instant'},
]})
d['entities'].append(e)
created['entity_message_send_dedup'] = 1

# --- Заметки и версии архитектурных узлов ---
def bump(node_id, note):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == node_id)
    n['notes'] = n['notes'].rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1
    bumped[node_id] = n['template_version']

bump('arch_svc_message',
     '#31: sendMessage принимает необязательный clientNonce — ключ идемпотентности для повторов из '
     'офлайн-очереди клиента: после валидаций в той же TX ищется ключ (sender, chat, clientNonce), при '
     'совпадении возвращается уже созданное сообщение без дубля; ключ пишется вместе с сообщением.')
bump('arch_repo_message',
     '#31: порт findByClientNonce/saveClientNonce и адаптер над message_send_dedup '
     '(MessageSendDedupJpaEntity, JpaMessageSendDedupRepository); записи каскадно удаляются с чатом/сообщением.')
bump('arch_db',
     '#31: таблица message_send_dedup — миграция V20261219_1__message_send_dedup.sql (датированная '
     'нумерация по TEAM.md), unique (sender_id, chat_id, client_nonce).')
bump('arch_ctrl_message',
     '#31: POST messages принимает clientNonce (необязательно) — ключ идемпотентности для повторов '
     'из офлайн-очереди Android; ответ — уже созданное сообщение при повторе.')
bump('arch_client',
     '#31: офлайн-кэш и очередь исходящих. ChatRepository поверх ApiClient+Room: cache-first чтение '
     '(чаты, лента, шапка чата, профили участников из таблицы users), очередь outbox (Room) — сжатие '
     'и шифрование SECRET при постановке, копирование чужих content:// в filesDir/outbox, немедленный '
     'flush при наличии сети, иначе WorkManager (NetworkType.CONNECTED + exponential backoff). Статусы '
     'pending/sending/error живут в Room и переживают рестарт; ретрай/удаление из пузыря строки очереди; '
     '«Очистить кэш» outbox не трогает. Повтор после обрыва несёт clientNonce — сервер не создаёт дубль.')

# --- DTO запроса отправки ---
sv = {x['id']: x for x in d['saved_services']}
dto = sv['dto_send_message_request']
dto['props']['dto_fields'].append('Message.clientNonce')
dto['props']['notes'] = dto['props']['notes'].rstrip() + (
    ' clientNonce — ключ идемпотентности (#31): повтор с тем же значением возвращает уже созданное '
    'сообщение (unique sender+chat+clientNonce), дубль не создаётся; nonce — крипто-IV, не ключ.')
dto['version'] = int(dto['version']) + 1
bumped['dto_send_message_request'] = dto['version']

comp = sv['comp_message_exchange']
comp['effects'].append('Идемпотентность отправки: clientNonce из офлайн-очереди — повтор возвращает '
                       'существующее сообщение (#31)')
comp['version'] = int(comp['version']) + 1
bumped['comp_message_exchange'] = comp['version']

# --- Журнал ---
d['changelog'].append({
    'id': 'changelog_31_offline_cache',
    'at': '2026-12-19 23:50:00',
    'kind': 'feat',
    'text': '#31 (B8): офлайн-кэш и очередь исходящих. Бэкенд (без смены версий): POST messages принимает '
            'clientNonce — ключ идемпотентности (таблица message_send_dedup, миграция V20261219_1, unique '
            'sender+chat+clientNonce): повтор из очереди клиента возвращает уже созданное сообщение вместо '
            'дубля; nonce в messages не трогаем (крипто-IV SECRET). Android: ChatRepository с cache-first '
            'чтением (чаты, лента, шапка, профили из Room) и очередь исходящих outbox — сжатие и шифрование '
            'SECRET при постановке, копирование чужих content:// в filesDir/outbox, немедленный flush при '
            'сети, иначе WorkManager (CONNECTED + exponential backoff); статусы pending/sending/error живут '
            'в Room и переживают рестарт, ретрай/удаление из пузыря; профили участников кэшируются для '
            'офлайн-экранов; «Очистить кэш» outbox не трогает.',
})

# --- Манифест ---
for k, v in bumped.items():
    el[k]['expected_version'] = v
el['table_message_send_dedup'] = {'element_id': 'table_message_send_dedup', 'kind': 'db_table',
                                  'expected_version': 1, 'expected_files': []}
el['entity_message_send_dedup'] = {'element_id': 'entity_message_send_dedup', 'kind': 'entity',
                                   'expected_version': 1, 'expected_files': []}
m['intent']['project_info']['spec_version'] += 1

save(LF, d)
save(MF, m)
print(bumped, 'created', created, 'spec', m['intent']['project_info']['spec_version'])
