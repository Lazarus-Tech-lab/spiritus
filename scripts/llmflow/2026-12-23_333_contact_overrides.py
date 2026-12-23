"""#333: своё имя и фото для контакта (видно только владельцу).

Бэкенд: таблица contact_overrides (V20261223_4), ContactOverrideService (переопределения зрителя — один запрос на
HTTP-запрос), ApiMapper.displayName/avatarUrl и ReactionService подставляют их для зрителя; realDisplayName в
UserResponse/ParticipantResponse; эндпоинты /api/users/{id}/contact/*, /api/users/me/contact-overrides,
/api/public/contact-avatars/{id}/{photoId}. Android: профиль пользователя — «Изменить контакт».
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

add_node('arch_svc_user', 'arch_svc_contactoverride', 'ContactOverrideService',
         '#333: своё имя (≤128, пусто — настоящее) и фото (как аватарка) для другого пользователя — видно только владельцу. '
         'nameFor/realNameFor/avatarUrlFor(viewer, user) — переопределения зрителя одним запросом на HTTP-запрос; '
         'смена имени, фото и приватности самим пользователем не влияет. Пустое переопределение удаляется. Себя — 400. '
         'Изменение — user.updated владельцу (синхронизация устройств).', 1660.0, 980.0, 'service')
add_node('arch_repo_postcommentread', 'arch_repo_contactoverride', 'ContactOverrideRepository',
         'Порт + JPA (#333): contact_overrides — findByOwner, find(owner, target), findById, save, delete.', 2060.0, 1120.0, 'repository')
add_edge(edges, 'arch_e_ctrluser_svcco', 'arch_ctrl_user', 'arch_svc_contactoverride', 'свои имена и фото контактов (#333)')
add_edge(edges, 'arch_e_svcco_repoco', 'arch_svc_contactoverride', 'arch_repo_contactoverride', 'порт ContactOverrideRepository')
add_edge(edges, 'arch_e_repoco_db', 'arch_repo_contactoverride', 'arch_db', 'JPA (PostgreSQL)')

bump('arch_ctrl_user', '#333: GET /api/users/me/contact-overrides, PUT /api/users/{id}/contact/name {displayName}, '
     'POST/DELETE /api/users/{id}/contact/avatar → UserResponse (для меня); публично /api/public/contact-avatars/{id}/{photoId}. '
     'UserResponse/ParticipantResponse.realDisplayName — настоящее имя, если переименован; имена и фото во всех ответах — для зрителя.')
bump('arch_client', '#333: профиль пользователя — «Изменить контакт» (переименовать, вернуть имя, своё фото с кадрированием, '
     'убрать), строка «Настоящее имя» (realDisplayName); подстановка делается сервером, клиенту ничего хранить не нужно.')

s = d['db_schema_diagram']
if not any(x['id'] == 'table_contact_overrides' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
    t.update(id='table_contact_overrides', label='contact_overrides', x=2200.0, y=40.0, entity_ref='', template_version=1,
             notes='#333: своё имя/фото пользователя target_id, видимое только owner_id. Уникально (owner_id, target_id).',
             db_columns=[col('id', 'uuid', pk=True), col('owner_id', 'uuid', ref='users.id'), col('target_id', 'uuid', ref='users.id'),
                         col('display_name', 'varchar(128)', True), col('avatar_storage_key', 'text', True), col('updated_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_co_owner', 'table_contact_overrides', 'table_users', 'owner_id -> users.id', 'foreign_key')
    add_edge(s['edges'], 'db_fk_co_target', 'table_contact_overrides', 'table_users', 'target_id -> users.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_333_contact_overrides', 'at': '2026-12-23 19:30:00', 'kind': 'feature',
                       'text': 'Своё имя и фото для контакта: видно только вам, изменения самого пользователя на них не влияют (#333).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
