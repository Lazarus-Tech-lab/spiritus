"""#318: фон чатов — общий и для каждого чата, синхронизация и «Поделиться».

Бэкенд: таблица chat_backgrounds (V20261223_1), ChatBackgroundService + ChatBackgroundRepository,
UserController GET /api/users/me/backgrounds, PUT/DELETE /api/users/me/backgrounds/{default|chatId};
изменение рассылает user.updated. Android: ChatBackgroundSpec, BackgroundView под лентой чата,
экран «Фон чата» (Dest.ChatBackground), карточка присланного фона. Веб — подпись «🎨 Фон чата».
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
nodes = d['diagrams'][0]['nodes']
edges = d['diagrams'][0]['edges']
node = lambda i: next(x for x in nodes if x['id'] == i)

def bump(i, note):
    n = node(i)
    n['notes'] = (n.get('notes') or '').rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1
    el[i]['expected_version'] = n['template_version']

def add_node(base_id, new_id, label, notes, x, y, kind):
    if any(x_['id'] == new_id for x_ in nodes): return
    n = copy.deepcopy(node(base_id))
    n.update(id=new_id, label=label, notes=notes, x=x, y=y, template_version=1, endpoints=[], methods=[])
    nodes.append(n)
    el[new_id] = {'element_id': new_id, 'kind': kind, 'expected_version': 1, 'expected_files': []}

def add_edge(lst, i, s, t, label, typ='dependency'):
    if any(e['id'] == i for e in lst): return
    lst.append({'id': i, 'source': s, 'target': t, 'type': typ, 'label': label, 'sequence': '',
                'cardinality': '', 'branch_kind': '', 'compensates_step': ''})

add_node('arch_svc_user', 'arch_svc_chatbackground', 'ChatBackgroundService',
         '#318: фоны чатов пользователя. list(user); set(user, chatId|null, spec) — spec ≤ 2000 символов, JSON-объект '
         'с type color|gradient|image (формат клиента сервер не разбирает), для чата — только участнику (иначе 404), '
         'повтор — обновление; reset(user, chatId|null). Каждое изменение публикует user.updated — другие устройства '
         'перечитывают фоны. Фоны личные: собеседник их не видит.', 1260.0, 980.0, 'service')
add_node('arch_repo_postcommentread', 'arch_repo_chatbackground', 'ChatBackgroundRepository',
         'Порт + JPA (#318): chat_backgrounds — findByUser, find(user, chatId|null), save, delete.', 1460.0, 1120.0, 'repository')
add_edge(edges, 'arch_e_ctrluser_svcbg', 'arch_ctrl_user', 'arch_svc_chatbackground', 'фоны чатов (#318)')
add_edge(edges, 'arch_e_svcbg_repobg', 'arch_svc_chatbackground', 'arch_repo_chatbackground', 'порт ChatBackgroundRepository')
add_edge(edges, 'arch_e_svcbg_repochat', 'arch_svc_chatbackground', 'arch_repo_chat', 'проверка участника')
add_edge(edges, 'arch_e_repobg_db', 'arch_repo_chatbackground', 'arch_db', 'JPA (PostgreSQL)')

bump('arch_ctrl_user', '#318: GET /api/users/me/backgrounds (общий — chatId null, и свои для чатов), '
     'PUT /api/users/me/backgrounds/{default|chatId} {spec} → ChatBackgroundResponse(chatId, spec, updatedAt), '
     'DELETE /api/users/me/backgrounds/{default|chatId} → 204 (чат — вернуть общий, default — фон темы).')
bump('arch_client', '#318: фон чатов — ChatBackgroundSpec (color/gradient/image, blur, dim; JSON на сервере), '
     'MainViewModel.backgrounds (кэш в настройках, синхронизация по user.updated), BackgroundView под лентой чата '
     '(размытие RenderEffect на Android 12+, раньше — уменьшением), экран «Фон чата» (Dest.ChatBackground: общий из '
     'Настроек, свой из меню чата; превью с пузырями, ползунки), «Поделиться» — сообщение spiritus-bg:v1:<base64url JSON> '
     '(картинка — копией-вложением), карточка с «Применить» (для чата / для всех), превью «🎨 Фон чата» в ленте и уведомлениях.')

s = d['db_schema_diagram']
if not any(x['id'] == 'table_chat_backgrounds' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
    t.update(id='table_chat_backgrounds', label='chat_backgrounds', x=1300.0, y=40.0, entity_ref='', template_version=1,
             notes='#318: фон чатов пользователя. chat_id NULL — общий фон. Уникально: (user_id, chat_id) при chat_id NOT NULL '
                   'и user_id при chat_id NULL (частичные индексы). spec — JSON-описание фона клиента (≤ 2000).',
             db_columns=[col('id', 'uuid', pk=True), col('user_id', 'uuid', ref='users.id'), col('chat_id', 'uuid', True, 'chats.id'),
                         col('spec', 'text'), col('updated_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_bg_user', 'table_chat_backgrounds', 'table_users', 'user_id -> users.id', 'foreign_key')
    add_edge(s['edges'], 'db_fk_bg_chat', 'table_chat_backgrounds', 'table_chats', 'chat_id -> chats.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_318_chat_backgrounds', 'at': '2026-12-23 13:00:00', 'kind': 'feature',
                       'text': 'Фон чатов: общий в настройках и свой для каждого чата — цвет, градиент или картинка, '
                               'размытие и затемнение; синхронизируется между устройствами, можно поделиться фоном (#318).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
