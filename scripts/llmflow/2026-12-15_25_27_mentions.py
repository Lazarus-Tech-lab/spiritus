"""#25 (бэкенд) + #27 (Android UI): упоминания @ник — backend 1.7.0 (V9), Android 1.9.0."""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped, created = {}, {}

# Таблица message_mentions (V9) — по образцу message_reactions
db = d['db_schema_diagram']
tpl = next(x for x in db['nodes'] if x['id'] == 'table_message_reactions')
t = copy.deepcopy(tpl)
t.update({'id': 'table_message_mentions', 'label': 'message_mentions', 'x': 1300.0, 'y': 760.0, 'template_version': 1,
          'entity_ref': 'entity_message_mention',
          'notes': 'Упоминания @ник (#25, V9): одна строка на (message_id, user_id), unique; разбор открытого текста при отправке/правке/пересылке, только участники чата и не автор; в SECRET упоминаний нет (шифротекст). ON DELETE CASCADE от messages.',
          'db_columns': [
              {'name': 'id', 'type': 'uuid', 'primary_key': True, 'nullable': False, 'references': ''},
              {'name': 'message_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'messages.id (ON DELETE CASCADE)'},
              {'name': 'user_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'users.id'},
              {'name': 'created_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''}]})
db['nodes'].append(t)
fk = next(e for e in db['edges'] if e['id'] == 'db_fk_reaction_message')
for eid, target, label in [('db_fk_mention_message', 'table_messages', 'message_id -> messages.id'),
                           ('db_fk_mention_user', 'table_users', 'user_id -> users.id')]:
    e = copy.deepcopy(fk); e.update({'id': eid, 'source': 'table_message_mentions', 'target': target, 'label': label})
    db['edges'].append(e)
created['table_message_mentions'] = ('db_table', 1)
d['entities'].append({'id': 'entity_message_mention', 'name': 'MessageMention', 'fields': [
    {'name': 'id', 'type': 'UUID'}, {'name': 'messageId', 'type': 'UUID'}, {'name': 'userId', 'type': 'UUID'},
    {'name': 'createdAt', 'type': 'Instant'}]})
created['entity_message_mention'] = ('entity', 1)

# Архитектура: MessageMentionRepository (без отдельного сервиса — разбор в MessageService)
g = d['diagrams'][0]
nodes = {n['id']: n for n in g['nodes']}
repo = copy.deepcopy(nodes['arch_repo_reaction'])
repo.update({'id': 'arch_repo_mention', 'label': 'MessageMentionRepository', 'x': 1260.0, 'y': 1080.0, 'template_version': 1,
             'notes': 'Порт + JPA: message_mentions — replaceForMessage (полная замена разбора), findByMessageId, countUnreadMentions (по lastReadAt, без удалённых). Читается также notification-модулем ради флага mentioned.'})
g['nodes'].append(repo)
proto = next(e for e in g['edges'] if e['id'] == 'arch_e_svcreaction_repo')
for eid, s, tg, label in [
        ('arch_e_svcmsg_repomention', 'arch_svc_message', 'arch_repo_mention', 'порт MessageMentionRepository'),
        ('arch_e_svcchat_repomention', 'arch_svc_chat', 'arch_repo_mention', 'mentionUnreadCount для ChatView'),
        ('arch_e_repomention_db', 'arch_repo_mention', 'arch_db', 'JPA (PostgreSQL)')]:
    e = copy.deepcopy(proto); e.update({'id': eid, 'source': s, 'target': tg, 'label': label})
    g['edges'].append(e)
created['arch_repo_mention'] = ('repository', 1)

def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_svc_message', 'Упоминания (#25): MentionParser разбирает @ник при отправке/правке/пересылке в message_mentions (участники, не автор; SECRET пропускается).')
note('arch_svc_chat', 'ChatView дополнен mentionUnreadCount (#25) — счётчик непрочитанных упоминаний по lastReadAt участника.')
note('arch_repo_user', 'Плюс findByUsernameIgnoreCase (#25) — разбор @ник обращается к логину без учёта регистра.')
note('arch_worker_notification', 'Payload notification.created дополнен флагом mentioned (#25): получатель упомянут в сообщении (MessageMentionReader по той же БД); снапшот при подписке считает флаг пакетно.')
note('arch_ctrl_events', 'Плюс поле mentioned в notification.created (#25).')
note('arch_client', 'Android 1.9.0 (#27): подсказки участников при вводе «@» (ui/ChatMentions.kt, чистая логика ui/MentionLogic.kt), подсветка упоминаний в пузырях с тапом → профиль (детектор в Initial-проходе, long-press и двойной тап не ломаются), бейдж «@N» в списке чатов; демон уведомляет при mentioned даже мимо настроек типа (mute B7 ещё нет).')

# DTO: ChatResponse.mentionUnreadCount + NotificationResponse.mentioned
c = next(x for x in d['saved_services'] if x['id'] == 'dto_chat_response')
if 'MessageMention.mentionUnreadCount' not in c['props']['dto_fields']:
    c['props']['dto_fields'] += ['MessageMention.mentionUnreadCount']
c['props']['notes'] = c['props']['notes'].rstrip() + ' mentionUnreadCount (#25) — непрочитанные упоминания текущего пользователя в чате (по lastReadAt, без удалённых сообщений).'
c['version'] += 1
bumped['dto_chat_response'] = c['version']

c = next(x for x in d['saved_services'] if x['id'] == 'dto_notification_response')
fields = c['props'].get('dto_fields', [])
if 'mentioned' not in fields:
    fields.append('mentioned')
    c['props']['dto_fields'] = fields
c['props']['notes'] = ((c['props'].get('notes') or '').rstrip() + ' mentioned (#25) — получатель упомянут @ником в этом сообщении.').strip()
c['version'] += 1
bumped['dto_notification_response'] = c['version']

c = next(x for x in d['saved_services'] if x['id'] == 'comp_message_exchange')
c['effects'].append('Упоминания @ник: разбор в message_mentions, счётчик mentionUnreadCount (#25)')
c['version'] += 1
bumped['comp_message_exchange'] = c['version']

c = next(x for x in d['saved_services'] if x['id'] == 'comp_notifications_sse')
c['effects'].append('Флаг mentioned в notification.created (#25)')
c['version'] += 1
bumped['comp_notifications_sse'] = c['version']

d['changelog'].append({'id': 'changelog_25_27_mentions', 'at': '2026-12-15 20:10:00', 'kind': 'feature',
    'text': 'Бэкенд 1.7.0 / Android 1.9.0 (#25 + #27): упоминания @ник полным стеком — таблица message_mentions (V9), разбор при отправке/правке/пересылке (участники, не автор; SECRET без упоминаний), mentionUnreadCount в ChatResponse, флаг mentioned в SSE-уведомлении; на Android подсказки при вводе «@», подсветка в пузырях с тапом в профиль и бейдж «@N» в списке.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
for k, (kind, v) in created.items():
    el[k] = {'element_id': k, 'kind': kind, 'expected_version': v, 'expected_files': []}
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, list(created), 'spec', m['intent']['project_info']['spec_version'])
