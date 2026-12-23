"""#332: кто видит фото профиля и публичное фото.

Бэкенд: users.avatar_privacy / avatar_privacy_exceptions / public_avatar_storage_key, таблица privacy_exceptions
(V20261223_3); AvatarPrivacyService (canSeeMain, avatarUrlFor — быстрый путь без запросов, исключения и участие
в чатах кэшируются на запрос); ApiMapper.avatarUrl и ReactionService — ссылка для зрителя; история фото и старая
ссылка /api/public/avatars/{userId} учитывают приватность. Android: AvatarPrivacyScreen (Dest.AvatarPrivacy).
"""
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
    n['template_version'] = int(n['template_version']) + 1; el[i]['expected_version'] = n['template_version']
def add_edge(lst, i, s, t, label, typ='dependency'):
    if not any(e['id'] == i for e in lst):
        lst.append({'id': i, 'source': s, 'target': t, 'type': typ, 'label': label, 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''})
def add_node(base, nid, label, notes, x, y, kind):
    if any(n['id'] == nid for n in nodes): return
    n = copy.deepcopy(node(base)); n.update(id=nid, label=label, notes=notes, x=x, y=y, template_version=1, endpoints=[], methods=[])
    nodes.append(n); el[nid] = {'element_id': nid, 'kind': kind, 'expected_version': 1, 'expected_files': []}

add_node('arch_svc_user', 'arch_svc_avatarprivacy', 'AvatarPrivacyService',
         '#332: кто видит фото профиля. Режим EVERYBODY (null) | NOBODY + исключения (DENY при «все», ALLOW при «никто»; '
         'пользователи и участники чатов). canSeeMain(viewer, owner): свой — да; «все» без исключений — да без запросов; '
         'неизвестный зритель — только «открыто всем»; иначе — по исключениям (кэш на HTTP-запрос). avatarUrlFor — основное, '
         'публичное (users.public_avatar_storage_key) или null. update — чаты только свои (404), ≤500 исключений, user.updated. '
         'setPublicPhoto/deletePublicPhoto (user_photos kind PUBLIC).', 1460.0, 980.0, 'service')
add_node('arch_repo_postcommentread', 'arch_repo_privacyexception', 'PrivacyExceptionRepository',
         'Порт + JPA (#332): privacy_exceptions — findByOwner(owner, setting), replaceAll.', 1860.0, 1120.0, 'repository')
add_edge(edges, 'arch_e_ctrluser_svcpriv', 'arch_ctrl_user', 'arch_svc_avatarprivacy', 'приватность фото (#332)')
add_edge(edges, 'arch_e_svcpriv_repoexc', 'arch_svc_avatarprivacy', 'arch_repo_privacyexception', 'порт PrivacyExceptionRepository')
add_edge(edges, 'arch_e_svcpriv_repochat', 'arch_svc_avatarprivacy', 'arch_repo_chat', 'участник чата-исключения')
add_edge(edges, 'arch_e_repoexc_db', 'arch_repo_privacyexception', 'arch_db', 'JPA (PostgreSQL)')

bump('arch_ctrl_user', '#332: GET/PUT /api/users/me/privacy/avatar (AvatarPrivacyResponse: visibility, allow/deny User/Chat ids, '
     'publicPhotoUrl), POST/DELETE /api/users/me/public-photo; GET /api/users/{id}/photos — кому основное не видно, только '
     'публичное. avatarUrl во всех ответах — для текущего зрителя (ApiMapper.avatarUrl, ReactionService).')
bump('arch_svc_user', '#332: getPublicAvatar (старая ссылка без зрителя) — основное, только если открыто всем без исключений, '
     'иначе публичное; publishUserUpdated публичный; dropPhotoByKey.')
bump('arch_client', '#332: «Кто видит фото профиля» (Настройки → Безопасность; Dest.AvatarPrivacy): все/никто, исключения '
     'из своих чатов (личный — пользователь, группа/канал — участники), публичное фото с кадрированием.')

s = d['db_schema_diagram']
t_users = next((x for x in s['nodes'] if x['id'] == 'table_users'), None)
if t_users is not None and not any(c['name'] == 'avatar_privacy' for c in t_users['db_columns']):
    for name, ty in (('avatar_privacy', 'varchar(16)'), ('avatar_privacy_exceptions', 'boolean'), ('public_avatar_storage_key', 'text')):
        t_users['db_columns'].append({'name': name, 'type': ty, 'primary_key': False, 'nullable': True, 'references': ''})
    t_users['notes'] = (t_users.get('notes') or '').rstrip() + ' #332: avatar_privacy (null — все, NOBODY), avatar_privacy_exceptions, public_avatar_storage_key.'
    t_users['template_version'] = int(t_users.get('template_version') or 1) + 1
if not any(x['id'] == 'table_privacy_exceptions' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
    t.update(id='table_privacy_exceptions', label='privacy_exceptions', x=1900.0, y=40.0, entity_ref='', template_version=1,
             notes='#332: исключения приватности: setting AVATAR, mode ALLOW|DENY, target_user_id или target_chat_id (участники чата).',
             db_columns=[col('id', 'uuid', pk=True), col('owner_id', 'uuid', ref='users.id'), col('setting', 'varchar(16)'),
                         col('mode', 'varchar(8)'), col('target_user_id', 'uuid', True, 'users.id'), col('target_chat_id', 'uuid', True, 'chats.id'),
                         col('created_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_pex_owner', 'table_privacy_exceptions', 'table_users', 'owner_id -> users.id', 'foreign_key')
    add_edge(s['edges'], 'db_fk_pex_chat', 'table_privacy_exceptions', 'table_chats', 'target_chat_id -> chats.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_332_avatar_privacy', 'at': '2026-12-23 18:30:00', 'kind': 'feature',
                       'text': 'Приватность фото профиля: все или никто с исключениями (люди и участники чатов) и публичное фото для тех, кому основное не видно (#332).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
