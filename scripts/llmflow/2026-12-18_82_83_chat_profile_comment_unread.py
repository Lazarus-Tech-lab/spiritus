"""#82 + #83: описание/аватарка групп и каналов (V14), непрочитанные комментарии под постами (V15).

Бэкенд 1.14.0 (было 1.13.0), Android 1.12.0 (versionCode 24). Код этих задач написал конвейер без
обновления llmflow/manifest — этот скрипт догоняет схему (правило CLAUDE.md №1).
"""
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
g = d['diagrams'][0]
nodes = {n['id']: n for n in g['nodes']}
db = d['db_schema_diagram']
dbn = {n['id']: n for n in db['nodes']}

def col(name, typ, nullable=True, pk=False, ref=''):
    return {'name': name, 'type': typ, 'primary_key': pk, 'nullable': nullable, 'references': ref}

def note(node, text, store, key):
    node['notes'] = ((node.get('notes') or '').rstrip() + ' ' + text).strip()
    node['template_version'] = int(node['template_version']) + 1
    store[key] = node['template_version']

def method(mid, name, text):
    return {'id': mid, 'name': name, 'kind': 'text', 'steps': [], 'links': [], 'description': text}

# ───────── #82: chats.description / chats.avatar_storage_key (V14)
t = dbn['table_chats']
t['db_columns'] += [col('description', 'varchar(255)'), col('avatar_storage_key', 'varchar(500)')]
note(t, '#82 (V14): description (до 255 символов, пусто = нет) и avatar_storage_key (avatars/{uuid}.{ext}) — только для GROUP/CHANNEL, в DIRECT/SECRET/SELF всегда NULL.', bumped, 'table_chats')
ent = next(e for e in d['entities'] if e['name'] == 'Chat')
ent['fields'] += [{'name': 'description', 'type': 'String'}, {'name': 'avatarStorageKey', 'type': 'String'}]
note(nodes['arch_dom_chat'], '#82: description (nullable, до 255, trim, пустая = null) и avatarStorageKey (nullable) — только GROUP/CHANNEL (setDescription/setAvatarStorageKey бросают для других типов).', bumped, 'arch_dom_chat')

svc = nodes['arch_svc_chat']
svc['methods'] += [
    method('meth_chat_update_profile', 'updateChatProfile',
           'Описание чата (#82): только GROUP/CHANNEL и только OWNER/ADMIN (иначе 403), до 255 символов (иначе 400), пустая строка очищает. Ответ — ChatView; после коммита chat.updated участникам.'),
    method('meth_chat_set_avatar', 'setChatAvatar',
           'Аватарка чата (#82): GROUP/CHANNEL, OWNER/ADMIN; JPEG/PNG/WebP до 10 МБ (иначе 400); файл avatars/{uuid}.{ext} в FileStorage, ключ в chats.avatar_storage_key; прежний файл удаляется после коммита.'),
    method('meth_chat_delete_avatar', 'deleteChatAvatar', 'Снять аватарку чата (#82): те же права, файл удаляется после коммита.'),
    method('meth_chat_public_avatar', 'getPublicChatAvatar',
           'Публичная отдача аватарки чата (#82) для GET /api/public/chats/{chatId}/avatar без авторизации; 404, если у чата нет аватарки или это не GROUP/CHANNEL. Как и аватарки пользователей, доступна по неугадываемому UUID.')]
note(svc, '#82: профиль группы/канала — описание и аватарка (updateChatProfile, setChatAvatar, deleteChatAvatar, getPublicChatAvatar).', bumped, 'arch_svc_chat')
note(nodes['arch_ctrl_chat'], '#82: PATCH /api/chats/{chatId}/profile {description}, POST (multipart file) и DELETE /api/chats/{chatId}/avatar — OWNER/ADMIN группы/канала; GET /api/public/chats/{chatId}/avatar (permitAll, в SecurityConfig.PUBLIC_PATHS) — публичная отдача. ChatResponse несёт description и avatarUrl.', bumped, 'arch_ctrl_chat')

c = next(x for x in d['saved_services'] if x['id'] == 'dto_chat_response')
c['props']['dto_fields'] += ['Chat.description', 'Chat.avatarUrl']
c['props']['notes'] = c['props'].get('notes', '').rstrip() + ' description/avatarUrl (#82) — только у GROUP/CHANNEL, иначе null.'
c['version'] += 1
bumped['dto_chat_response'] = c['version']

# ───────── #83: post_comment_reads (V15), unreadCommentCount
tpl = dbn['table_message_reactions']
nt = copy.deepcopy(tpl)
nt.update({'id': 'table_post_comment_reads', 'label': 'post_comment_reads', 'x': 1300.0, 'y': 820.0, 'template_version': 1,
           'entity_ref': 'entity_post_comment_read',
           'notes': 'Отметки прочтения комментариев (#83, V15): одна строка на пару (post_id, user_id) — read_at двигается только вперёд. ON DELETE CASCADE от messages (физическое удаление поста). Счётчик непрочитанных: без строки — все чужие неудалённые комментарии, со строкой — созданные позже read_at.',
           'db_columns': [col('id', 'uuid', False, True),
                          col('post_id', 'uuid', False, False, 'messages.id (ON DELETE CASCADE)'),
                          col('user_id', 'uuid', False, False, 'users.id'),
                          col('read_at', 'timestamptz', False)]})
db['nodes'].append(nt)
fk = next(e for e in db['edges'] if e['id'] == 'db_fk_reaction_message')
for eid, target, label in [('db_fk_commentread_post', 'table_messages', 'post_id -> messages.id'),
                           ('db_fk_commentread_user', 'table_users', 'user_id -> users.id')]:
    e = copy.deepcopy(fk); e.update({'id': eid, 'source': 'table_post_comment_reads', 'target': target, 'label': label})
    db['edges'].append(e)
created['table_post_comment_reads'] = ('db_table', 1)
d['entities'].append({'id': 'entity_post_comment_read', 'name': 'PostCommentRead', 'fields': [
    {'name': 'id', 'type': 'UUID'}, {'name': 'postId', 'type': 'UUID'}, {'name': 'userId', 'type': 'UUID'},
    {'name': 'readAt', 'type': 'Instant'}]})
created['entity_post_comment_read'] = ('entity', 1)

repo = copy.deepcopy(nodes['arch_repo_reaction'])
repo.update({'id': 'arch_repo_postcommentread', 'label': 'PostCommentReadRepository', 'x': 1260.0, 'y': 1120.0, 'template_version': 1,
             'notes': 'Порт + JPA (#83): post_comment_reads — findReadAtBatch(user, посты) и saveReadAt (upsert, read_at только вперёд).'})
g['nodes'].append(repo)
proto = next(e for e in g['edges'] if e['id'] == 'arch_e_svcreaction_repo')
for eid, s, tg, label in [('arch_e_svcmsg_repocommentread', 'arch_svc_message', 'arch_repo_postcommentread', 'порт PostCommentReadRepository'),
                          ('arch_e_repocommentread_db', 'arch_repo_postcommentread', 'arch_db', 'JPA (PostgreSQL)')]:
    e = copy.deepcopy(proto); e.update({'id': eid, 'source': s, 'target': tg, 'label': label})
    g['edges'].append(e)
created['arch_repo_postcommentread'] = ('repository', 1)

msvc = nodes['arch_svc_message']
msvc['methods'] += [
    method('meth_msg_mark_comments_read', 'markCommentsRead',
           'Отметить тред комментариев под постом прочитанным (#83): только участник чата (иначе 403/404); пишет серверный маркер (user, post) → read_at, виден со всех устройств; сдвигается только вперёд.'),
    method('meth_msg_unread_comments', 'unreadCommentsByPostIds',
           'Непрочитанные комментарии под постами страницы ленты (#83), двумя батч-запросами без N+1: без маркера — все чужие неудалённые, с маркером — созданные позже read_at. Идёт в MessageResponse.unreadCommentCount; в превью списка чатов — 0.')]
note(msvc, '#83: unreadCommentsByPostIds и markCommentsRead — серверный счётчик непрочитанных комментариев под постами канала.', bumped, 'arch_svc_message')
note(nodes['arch_ctrl_message'], 'POST /api/chats/{chatId}/messages/{postId}/comments/read (#83) — 204, отметка треда прочитанным.', bumped, 'arch_ctrl_message')
note(nodes['arch_repo_message'], '#83: countUnreadCommentsAll / countUnreadCommentsAfterRead — батч-счёт непрочитанных комментариев по постам.', bumped, 'arch_repo_message')

c = next(x for x in d['saved_services'] if x['id'] == 'dto_message_response')
c['props']['dto_fields'] += ['unreadCommentCount']
c['props']['notes'] = c['props'].get('notes', '').rstrip() + ' unreadCommentCount (#83) — непрочитанные комментарии под постом канала (в превью списка чатов 0).'
c['version'] += 1
bumped['dto_message_response'] = c['version']
c = next(x for x in d['saved_services'] if x['id'] == 'comp_message_exchange')
c['effects'].append('Непрочитанные комментарии под постами канала: серверный маркер (user, post), unreadCommentCount в ленте (#83)')
c['version'] += 1
bumped['comp_message_exchange'] = c['version']

# ───────── клиент
note(nodes['arch_client'], 'Android 1.12.0: (#82) экран профиля группы/канала — описание и аватарка, правка для OWNER/ADMIN, обновление по SSE chat.updated; (#83) под постом канала акцентный бейдж непрочитанных комментариев, открытие треда отмечает его прочитанным (POST …/comments/read); (#77) быстрый ряд реакций из 14 эмодзи с недавними первыми.', bumped, 'arch_client')

d['changelog'] += [
    {'id': 'changelog_82_chat_profile', 'at': '2026-12-18 12:00:00', 'kind': 'feature',
     'text': 'Бэкенд 1.14.0 (#82): описание и аватарка групп и каналов — chats.description / avatar_storage_key (V14), PATCH …/profile, POST/DELETE …/avatar (OWNER/ADMIN), публичная отдача GET /api/public/chats/{chatId}/avatar, description/avatarUrl в ChatResponse. Только GROUP/CHANNEL.'},
    {'id': 'changelog_83_comment_unread', 'at': '2026-12-18 12:00:01', 'kind': 'feature',
     'text': 'Бэкенд 1.14.0 / Android 1.12.0 (#83): таблица post_comment_reads (V15), POST …/comments/read, unreadCommentCount в MessageResponse (батч без N+1); бейдж непрочитанных комментариев под постами канала. Посты без отметки считают непрочитанными все чужие комментарии.'},
]
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
for k, (kind, v) in created.items():
    el[k] = {'element_id': k, 'kind': kind, 'expected_version': v, 'expected_files': []}
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, list(created), 'spec', m['intent']['project_info']['spec_version'])
