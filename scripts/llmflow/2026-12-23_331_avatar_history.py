"""#331: история фото профиля.

Бэкенд: таблица user_photos (V20261223_2; id = uuid ключа avatars/{uuid}.{ext}), UserPhotoRepository; setAvatar
больше не удаляет прошлую аватарку, deleteAvatar/deletePhoto возвращают предыдущую, setMainPhoto;
ссылка на фото /api/public/avatars/{userId}/photos/{photoId}; GET /api/users/{id}/photos,
DELETE /api/users/me/photos/{id}, PUT /api/users/me/photos/{id}/main. Android: PhotoHistoryViewer.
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

if not any(x['id'] == 'arch_repo_userphoto' for x in nodes):
    n = copy.deepcopy(node('arch_repo_postcommentread'))
    n.update(id='arch_repo_userphoto', label='UserPhotoRepository', x=1660.0, y=1120.0, template_version=1,
             notes='Порт + JPA (#331): user_photos — findByUser(user, kind) новые первыми, findById, save, delete.')
    nodes.append(n)
    el['arch_repo_userphoto'] = {'element_id': 'arch_repo_userphoto', 'kind': 'repository', 'expected_version': 1, 'expected_files': []}
add_edge(edges, 'arch_e_svcuser_repophoto', 'arch_svc_user', 'arch_repo_userphoto', 'порт UserPhotoRepository')
add_edge(edges, 'arch_e_repophoto_db', 'arch_repo_userphoto', 'arch_db', 'JPA (PostgreSQL)')

bump('arch_svc_user', '#331: история фото — setAvatar добавляет фото в user_photos (id = uuid ключа файла) и не удаляет '
     'прошлое; deleteAvatar/deletePhoto удаляют фото, основным становится следующее по свежести; setMainPhoto поднимает '
     'фото наверх истории; getPublicPhoto(user, photoId) — отдача по id.')
bump('arch_ctrl_user', '#331: GET /api/users/{id}/photos (UserPhotoResponse id, url, createdAt; новые первыми), '
     'DELETE /api/users/me/photos/{photoId}, PUT /api/users/me/photos/{photoId}/main → UserResponse; '
     'публично GET /api/public/avatars/{userId}/photos/{photoId} (кэш 30 дней). avatarUrl теперь — ссылка на текущее фото по id.')
bump('arch_client', '#331: тап по аватарке в профиле — PhotoHistoryViewer (листание до прошлых фото; свой профиль — '
     '«Изменить фото», «Сделать основным», «Удалить»).')

s = d['db_schema_diagram']
if not any(x['id'] == 'table_user_photos' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
    t.update(id='table_user_photos', label='user_photos', x=1600.0, y=40.0, entity_ref='', template_version=1,
             notes='#331: фото профиля. kind MAIN — история основных (текущая = users.avatar_storage_key), PUBLIC — публичное '
                   'фото (#332). id = uuid из ключа файла avatars/{uuid}.{ext} — ссылка без запроса и не угадывается.',
             db_columns=[col('id', 'uuid', pk=True), col('user_id', 'uuid', ref='users.id'), col('kind', 'varchar(16)'),
                         col('storage_key', 'varchar(255)'), col('created_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_photo_user', 'table_user_photos', 'table_users', 'user_id -> users.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_331_avatar_history', 'at': '2026-12-23 16:00:00', 'kind': 'feature',
                       'text': 'История фото профиля: новая аватарка не затирает прошлую, по тапу на аватарку можно листать прошлые фото (#331).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
