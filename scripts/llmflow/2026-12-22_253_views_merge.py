"""#253 + #261: слияние второй реализации UI на View (PR #266) поверх #256.

Решение владельца: в master остаётся реализация из PR #266, конфликты — в пользу правок
первой тестовой сборки (#261). Из #256 сохранены бэкенд 1.24.0 («Комментарии канала» для
OWNER/ADMIN, исправленный маркер прочтения) и на Android — строки «Комментарии канала» в
ленте чатов (`ui/chats/CommentThreads.kt`) с экраном `ChannelCommentsScreen`
(Dest.ChannelComments). Android 1.24.0 → 1.25.0 (versionCode 44 → 45).
"""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client',
     '1.25.0 (#253 + #261, PR #266 поверх #256): UI заменён второй реализацией на View — свой кит '
     'ui/kit (Reactive, палитры-токены, DSL, Navigator со свайпом назад, OverlayHost), пакеты экранов '
     'ui/home, ui/chats, ui/chat (ChatScreen, ChatTimeline, ChatAdapter + MessageView + MediaViews, '
     'Composer + RichInput на EditText, Recorders, MessageMenu, MessagePanel, MediaViewer, PhotoEditor, '
     'CommentsScreen, ChannelCommentsScreen, ChatMediaPane), ui/settings, ui/profile, ui/search, '
     'ui/newchat, ui/stickers, ui/auth, ui/AppDialogs. Из #256 сохранены строки «Комментарии канала» в '
     'ленте (ui/chats/CommentThreads.kt, withCommentThreads) и экран Dest.ChannelComments поверх '
     'GET /api/chats/{id}/comments + POST …/comments/read. Правки первой тестовой сборки (#261): '
     'шапка под статус-баром (insets при добавлении экрана), свайп папок с порогом ¼ и анимацией, '
     'очередь исходящих по порядку и при появлении сети (SpiritusApp → repo.flush), очистка поля '
     'сразу, «Соединение…/Обновление…» в шапке чата, мин. ширина пузыря с ответом, пост канала с '
     'L-линией к комментариям, «Просмотры», реакции: свайп-полоса, полная сетка, набор в настройках '
     '(SettingsStore.reactionSet, Dest.ReactionSettings). Бэкенд в этом слиянии не менялся.')

d['changelog'].append({
    'id': 'changelog_253_views_merge',
    'at': '2026-12-22 20:00:00',
    'kind': 'feat',
    'text': 'Android 1.25.0: в master слита реализация нового интерфейса из PR #266 (по решению '
            'владельца — вместо #256), с правками первой тестовой сборки (#261): шапка, свайп папок, '
            'отправка очереди при появлении сети, индикатор соединения, ширина пузырей, посты канала '
            'с линией к комментариям, «Просмотры», реакции со свайпом и настройкой набора. Сохранены '
            'бэкенд 1.24.0 и строки «Комментарии канала» в ленте чатов с отдельным экраном.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
