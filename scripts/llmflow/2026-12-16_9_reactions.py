"""#9: реакции на сообщения — backend 1.5.0 (V8), Android 1.7.0."""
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

# Таблица message_reactions (V8) — по образцу user_sticker_packs
db = d['db_schema_diagram']
tpl = next(x for x in db['nodes'] if x['id'] == 'table_user_sticker_packs')
t = copy.deepcopy(tpl)
t.update({'id': 'table_message_reactions', 'label': 'message_reactions', 'x': 1300.0, 'y': 680.0, 'template_version': 1,
          'entity_ref': 'entity_message_reaction',
          'notes': 'Реакции на сообщения (#9, V8): одна на пользователя на сообщение — unique (message_id, user_id), новая заменяет прежнюю. ON DELETE CASCADE от messages (физическое удаление истёкших SECRET). Индекс по message_id.',
          'db_columns': [
              {'name': 'id', 'type': 'uuid', 'primary_key': True, 'nullable': False, 'references': ''},
              {'name': 'message_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'messages.id (ON DELETE CASCADE)'},
              {'name': 'user_id', 'type': 'uuid', 'primary_key': False, 'nullable': False, 'references': 'users.id'},
              {'name': 'emoji', 'type': 'varchar(16)', 'primary_key': False, 'nullable': False, 'references': ''},
              {'name': 'created_at', 'type': 'timestamptz', 'primary_key': False, 'nullable': False, 'references': ''}]})
db['nodes'].append(t)
fk = next(e for e in db['edges'] if e['id'] == 'db_fk_userpack_user')
for eid, target, label in [('db_fk_reaction_message', 'table_messages', 'message_id -> messages.id'),
                           ('db_fk_reaction_user', 'table_users', 'user_id -> users.id')]:
    e = copy.deepcopy(fk); e.update({'id': eid, 'source': 'table_message_reactions', 'target': target, 'label': label})
    db['edges'].append(e)
created['table_message_reactions'] = ('db_table', 1)
d['entities'].append({'id': 'entity_message_reaction', 'name': 'MessageReaction', 'fields': [
    {'name': 'id', 'type': 'UUID'}, {'name': 'messageId', 'type': 'UUID'}, {'name': 'userId', 'type': 'UUID'},
    {'name': 'emoji', 'type': 'String'}, {'name': 'createdAt', 'type': 'Instant'}]})
created['entity_message_reaction'] = ('entity', 1)

# Архитектура: ReactionService + MessageReactionRepository
g = d['diagrams'][0]
nodes = {n['id']: n for n in g['nodes']}
svc = copy.deepcopy(nodes['arch_svc_stickerpack'])
svc.update({'id': 'arch_svc_reaction', 'label': 'ReactionService', 'x': 620.0, 'y': 1020.0, 'template_version': 1,
            'notes': 'Реакции на сообщения (#9). Ставить может любой участник чата (в канале — и подписчик), одна реакция на пользователя: новая заменяет прежнюю, повтор той же — без изменений и без события. Удалённое сообщение — 400, чужой чат/истёкшее — 404, не участник — 403. После коммита — ChatEvent message.reactions.',
            'methods': [
                {'id': 'meth_reaction_react', 'name': 'react', 'kind': 'text', 'steps': [], 'links': [],
                 'description': 'Поставить/заменить реакцию: проверить участника и сообщение, нормализовать эмодзи (1..16 символов, без обычного текста — иначе 400), сохранить, опубликовать message.reactions.'},
                {'id': 'meth_reaction_unreact', 'name': 'unreact', 'kind': 'text', 'steps': [], 'links': [],
                 'description': 'Снять свою реакцию; если её не было — ничего, без события.'},
                {'id': 'meth_reaction_summary', 'name': 'summary', 'kind': 'text', 'steps': [], 'links': [],
                 'description': 'Сводка по сообщению для зрителя: [{emoji, count, mine}], по убыванию count, при равенстве — по первому появлению. summaries — пакетно для страницы.'}]})
g['nodes'].append(svc)
repo = copy.deepcopy(nodes['arch_repo_stickerpack'])
repo.update({'id': 'arch_repo_reaction', 'label': 'MessageReactionRepository', 'x': 1260.0, 'y': 1000.0, 'template_version': 1,
             'notes': 'Порт + JPA: message_reactions — find/save (upsert по message_id+user_id)/delete, findByMessageId(s).'})
g['nodes'].append(repo)
proto = next(e for e in g['edges'] if e['id'] == 'arch_e_csticker_svc')
for eid, s, tg, label in [
        ('arch_e_cmsg_svcreaction', 'arch_ctrl_message', 'arch_svc_reaction', 'PUT/DELETE …/messages/{id}/reaction'),
        ('arch_e_svcreaction_repo', 'arch_svc_reaction', 'arch_repo_reaction', 'порт MessageReactionRepository'),
        ('arch_e_svcreaction_repomsg', 'arch_svc_reaction', 'arch_repo_message', 'сообщение того же чата, не удалённое'),
        ('arch_e_svcreaction_queue', 'arch_svc_reaction', 'arch_queue', 'ChatEvent message.reactions (после коммита)'),
        ('arch_e_repreaction_db', 'arch_repo_reaction', 'arch_db', 'JPA (PostgreSQL)')]:
    e = copy.deepcopy(proto); e.update({'id': eid, 'source': s, 'target': tg, 'label': label})
    g['edges'].append(e)
created['arch_svc_reaction'] = ('service', 1)
created['arch_repo_reaction'] = ('repository', 1)

def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']
note('arch_ctrl_message', 'PUT /api/chats/{chatId}/messages/{messageId}/reaction {emoji} и DELETE …/reaction (#9) — ответ MessageResponse со свежими reactions.')
note('arch_queue', 'chat.# несёт и message.reactions (#9).')
note('arch_worker_notification', 'message.reactions (#9) — в списке известных типов, рассылается как message.updated (и автору — для других устройств).')
note('arch_ctrl_events', 'Плюс message.reactions (#9).')
note('arch_client', 'Android 1.7.0 (#9): чипы реакций под пузырём (моя — с рамкой, тап — поставить/снять), ряд быстрых реакций в меню сообщения, двойной тап — 👍; оптимистично с откатом при ошибке; по SSE message.reactions сообщение перечитывается.')

# DTO
c = next(x for x in d['saved_services'] if x['id'] == 'dto_message_response')
c['props']['dto_fields'] += ['ReactionResponse[] reactions']
c['props']['notes'] = c['props']['notes'].rstrip() + ' reactions — [{emoji, count, mine}] (#9), по убыванию count; у удалённого сообщения пусто.'
c['version'] += 1
bumped['dto_message_response'] = c['version']
c = next(x for x in d['saved_services'] if x['id'] == 'comp_message_exchange')
c['effects'].append('Реакции на сообщения: одна на пользователя, событие message.reactions (#9)')
c['version'] += 1
bumped['comp_message_exchange'] = c['version']
c = next(x for x in d['saved_services'] if x['id'] == 'comp_notifications_sse')
c['effects'].append('SSE message.reactions (#9)')
c['version'] += 1
bumped['comp_notifications_sse'] = c['version']

d['changelog'].append({'id': 'changelog_9_reactions', 'at': '2026-12-16 02:00:00', 'kind': 'feature',
    'text': 'Бэкенд 1.5.0 / Android 1.7.0 (#9): реакции на сообщения — таблица message_reactions (V8, одна реакция на пользователя), PUT/DELETE …/messages/{id}/reaction, reactions в MessageResponse, событие message.reactions; на Android чипы под пузырём, ряд в меню, двойной тап — 👍.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
for k, (kind, v) in created.items():
    el[k] = {'element_id': k, 'kind': kind, 'expected_version': v, 'expected_files': []}
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, list(created), 'spec', m['intent']['project_info']['spec_version'])
