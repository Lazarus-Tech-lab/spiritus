"""#253: редизайн Android на View без Compose + лента «Комментарии канала» (backend 1.24.0, Android 1.24.0)."""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8').replace(b'\n', EOL[p]))
EOL = {p: b'\r\n' if b'\r\n' in open(p, 'rb').read() else b'\n' for p in (LF, MF)}
d, m = load(LF), load(MF)
if any(c['id'] == 'changelog_253_views_redesign' for c in d['changelog']):
    sys.exit('уже применено')
el = m['intent']['elements']
bumped = {}

def note(nid, text, first=False):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    old = (n.get('notes') or '').strip()
    n['notes'] = (text + ' ' + old if first else old + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client', '#253 (Android 1.24.0) — ГЛАВНОЕ ДЛЯ UI: Jetpack Compose удалён полностью, весь интерфейс на Android View, '
     'разметка — Kotlin-DSL кита ui/kit (Dsl, Theme.themed, Navigator, Screen, Overlay, Reactive, Insets, Palette), XML-layout и Compose не добавлять. '
     'Упоминания Compose, composable, remember*, *Screens.kt и ui/Chat*.kt ниже — история: логика та же, файлы другие (карта — CLAUDE.md, «Android»). '
     'Телефон: низ «Чаты/Профиль/Настройки», бокового меню и вкладки «Контакты» нет (люди — по «+»), переключатель темы слева от поиска, '
     'стикеры и «Пригласить друзей» в настройках, «Избранное» на сером фоне; меню сообщения — копия пузыря, лента реакций сверху, действия снизу; '
     'закреплённое сообщение под шапкой чата с откреплением; кнопка комментариев под постом канала. '
     'Планшет (sw ≥ 600dp, TabletShell): полоса разделов, лента (сжимается до аватарок, «+» внизу), чат, правая панель (вложения, стикеры, комментарии); '
     'папки — «Как на телефоне» или «Сбоку». Для OWNER/ADMIN канала — строка «Комментарии канала» под каналом в ленте и экран с группировкой по постам.', first=True)
note('arch_ctrl_message', '#253: ChannelCommentsController — GET /api/chats/comment-threads → CommentThreadResponse[]; '
     'GET /api/chats/{chatId}/comments?cursor=&limit= → ChannelCommentsResponse (items новейшие первыми, posts — их посты); '
     'POST /api/chats/{chatId}/comments/read → 204. Только OWNER/ADMIN канала (иначе 403), не канал — 400.')
note('arch_svc_message', '#253: listCommentThreads (каналы, где пользователь OWNER/ADMIN и комментарии включены или уже есть), '
     'listChannelComments (курсор createdAt+id, посты пачкой), markChannelCommentsRead (маркеры post_comment_reads из #83 по всем постам с непрочитанным). Новых таблиц нет.')
note('arch_repo_chat', '#253: findAdministeredChannels(userId) — каналы с ролью OWNER/ADMIN.')
note('arch_repo_message', '#253: findChannelComments (курсор), findLastCommentsByChatIds, countUnreadCommentsByChatIds → chatId → postId → число.')
note('arch_repo_postcommentread', '#253: исправлен порядок аргументов (user, post) при записи маркера — до 1.24.0 прочтение комментариев (#83) не сохранялось.')

def dto(sid, name, desc, notes, fields):
    s = copy.deepcopy(next(x for x in d['saved_services'] if x['id'] == 'dto_chat_folder_response'))
    s.update(id=sid, name=name, description=desc, version=1)
    s['props'].update(label=name, notes=notes, dto_fields=fields)
    s['inputs'][0]['dto_ref'] = s['outputs'][0]['dto_ref'] = sid
    d['saved_services'].append(s)
    el[sid] = {'element_id': sid, 'kind': 'component:dto', 'expected_version': 1, 'expected_files': []}

dto('dto_channel_comments_response', 'ChannelCommentsResponse', 'Лента «Комментарии канала»',
    '#253: items — MessageResponse[] (новейшие первыми), posts — MessageResponse[] постов, к которым они относятся, nextCursor, unreadCount по всему каналу.',
    ['items', 'posts', 'nextCursor', 'unreadCount'])
dto('dto_comment_thread_response', 'CommentThreadResponse', 'Строка «Комментарии канала» в списке чатов',
    '#253: lastComment = null, если комментариев ещё нет.', ['chatId', 'title', 'lastComment', 'unreadCount'])

d['changelog'].append({
    'id': 'changelog_253_views_redesign', 'at': '2026-12-22 18:00:00', 'kind': 'feat',
    'text': 'Android 1.24.0: новый интерфейс для телефона и планшета, UI переписан с Jetpack Compose на Android View. '
            'Backend 1.24.0: лента «Комментарии канала» для администраторов, исправлено сохранение прочтения комментариев (#253).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
