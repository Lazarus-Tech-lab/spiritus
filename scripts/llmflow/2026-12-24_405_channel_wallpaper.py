"""#405: фон канала/группы от администратора для всех участников; участник может отключить у себя.

Бэкенд: таблицы chat_wallpapers, chat_wallpaper_opt_outs (V20261224_4), ChatWallpaperService + ChatWallpaperRepository,
ChatWallpaperController PUT/DELETE /api/chats/{chatId}/wallpaper, PUT /api/chats/{chatId}/wallpaper/hidden;
ChatResponse.wallpaper/wallpaperHidden; картинку фона отдаёт участникам AttachmentService. Android: порядок
«свой фон чата → фон чата от администратора → общий», «Фон для всех» в меню модератора, переключатель в настройках чата.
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

add_node('arch_svc_chatbackground', 'arch_svc_chatwallpaper', 'ChatWallpaperService',
         '#405: фон канала/группы от владельца или администратора — видят все участники. set(actor, chatId, spec) — '
         'валидация как у личного фона (ChatBackgroundService.validate), картинка (attachmentId в spec) — своя загрузка или '
         'текущий фон чата; reset; setHidden(user, chatId, hidden) — участник отключает фон у себя. Изменение фона — '
         'chat.updated всем, отключение — user.updated своим устройствам. Не CHANNEL/GROUP — 400, не модератор — 403.', 1260.0, 1120.0, 'service')
add_node('arch_repo_chatbackground', 'arch_repo_chatwallpaper', 'ChatWallpaperRepository',
         'Порт + JPA (#405): chat_wallpapers (find, findByChatIds — батч для списка чатов, save, delete), '
         'chat_wallpaper_opt_outs (hiddenFor, setHidden), isWallpaperOfChatWith(attachment, user) — доступ к картинке.', 1460.0, 1260.0, 'repository')
add_node('arch_ctrl_user', 'arch_ctrl_chatwallpaper', 'ChatWallpaperController',
         '#405: PUT /api/chats/{chatId}/wallpaper {spec} → {chatId, spec, updatedAt}; DELETE → 204; '
         'PUT /api/chats/{chatId}/wallpaper/hidden {hidden} → 204.', 1060.0, 1120.0, 'controller')
add_edge(edges, 'arch_e_ctrlwp_svcwp', 'arch_ctrl_chatwallpaper', 'arch_svc_chatwallpaper', 'фон чата для всех (#405)')
add_edge(edges, 'arch_e_svcwp_repowp', 'arch_svc_chatwallpaper', 'arch_repo_chatwallpaper', 'порт ChatWallpaperRepository')
add_edge(edges, 'arch_e_svcwp_repochat', 'arch_svc_chatwallpaper', 'arch_repo_chat', 'роль участника')
add_edge(edges, 'arch_e_repowp_db', 'arch_repo_chatwallpaper', 'arch_db', 'JPA (PostgreSQL)')

bump('arch_ctrl_chat', '#405: ChatResponse.wallpaper (JSON фона от администратора) и wallpaperHidden (я отключил) — батчем в toChatResponses.')
bump('arch_svc_attachment', '#405: неприкреплённое вложение отдаётся не только загрузившему, но и участникам чата, где оно — фон (isWallpaperOfChatWith).')
bump('arch_client', '#405: фон чата — свой для чата → фон от администратора (ChatResponse.wallpaper, если не wallpaperHidden) → общий '
     '(resolveBackground); у владельца/администратора канала или группы — «Фон для всех» в меню (Dest.ChatBackground(chatId, forAll), '
     'тот же экран, сохранение — PUT /api/chats/{id}/wallpaper); в настройках чата — «Показывать фон чата».')

s = d['db_schema_diagram']
col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
base = next(x for x in s['nodes'] if x['id'] == 'table_chat_backgrounds')
if not any(x['id'] == 'table_chat_wallpapers' for x in s['nodes']):
    t = copy.deepcopy(base)
    t.update(id='table_chat_wallpapers', label='chat_wallpapers', x=1300.0, y=260.0, entity_ref='', template_version=1,
             notes='#405: фон чата от администратора (канал, группа) — один на чат. spec — JSON фона клиента (≤ 2000), '
                   'attachment_id — картинка фона (участникам чата отдаётся по isWallpaperOfChatWith).',
             db_columns=[col('chat_id', 'uuid', pk=True, ref='chats.id'), col('spec', 'text'), col('attachment_id', 'uuid', True, 'attachments.id'),
                         col('updated_by', 'uuid', True, 'users.id'), col('updated_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_wp_chat', 'table_chat_wallpapers', 'table_chats', 'chat_id -> chats.id', 'foreign_key')
if not any(x['id'] == 'table_chat_wallpaper_opt_outs' for x in s['nodes']):
    t = copy.deepcopy(base)
    t.update(id='table_chat_wallpaper_opt_outs', label='chat_wallpaper_opt_outs', x=1300.0, y=440.0, entity_ref='', template_version=1,
             notes='#405: участник отключил фон чата у себя. PK (chat_id, user_id).',
             db_columns=[col('chat_id', 'uuid', pk=True, ref='chats.id'), col('user_id', 'uuid', pk=True, ref='users.id'), col('created_at', 'timestamptz')])
    s['nodes'].append(t)
    add_edge(s['edges'], 'db_fk_wpo_chat', 'table_chat_wallpaper_opt_outs', 'table_chats', 'chat_id -> chats.id', 'foreign_key')
    add_edge(s['edges'], 'db_fk_wpo_user', 'table_chat_wallpaper_opt_outs', 'table_users', 'user_id -> users.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_405_channel_wallpaper', 'at': '2026-12-24 13:00:00', 'kind': 'feature',
                       'text': 'Фон канала или группы от администратора — его видят все участники; каждый может отключить у себя (#405).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
