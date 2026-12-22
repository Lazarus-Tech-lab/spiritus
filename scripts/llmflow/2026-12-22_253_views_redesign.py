"""#253 + #261: новый дизайн Android и уход с Jetpack Compose на классические View.

Android (клиент, бэкенд и контракт API не менялись): весь UI переписан на View — свой
UI-кит ui/kit (Reactive-состояние, палитра-токены, DSL, Screen/Navigator с анимацией и
свайпом назад, оверлеи: лист, диалог, меню, подтверждения), оболочки телефона (нижняя
панель) и планшета (rail + колонка списка + правая панель), лента и чат на RecyclerView,
все экраны настроек/профилей/поиска/стикеров/редакторов. Пакет legacy, мосты ComposeView,
зависимости Compose и плагин kotlin.compose удалены. Правки первой тестовой сборки (#261):
шапка под статус-баром, свайп папок короче и с анимацией, очередь исходящих отправляется
при появлении сети по порядку, поле ввода чистится сразу, мин. ширина пузыря с ответом,
посты канала с линией иерархии и комментариями под постом, «Кто прочитал» → «Просмотры»,
реакции — полоса со свайпом и полная сетка + настройка набора. Версии не поднимались
(фича-ветка; поднимет релиз).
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
     '#253 (новый дизайн, уход с Compose): UI Android целиком на классических View, Jetpack '
     'Compose удалён (пакет legacy, мосты ComposeView, BOM, material3, плагин kotlin.compose; '
     'вместо activity-compose/viewmodel-compose — activity-ktx/lifecycle-viewmodel-ktx). '
     'Свой UI-кит ui/kit: Reactive (state/derived/effect вместо mutableStateOf/LaunchedEffect), '
     'Palette — токены макета (палитры spiritus по умолчанию / dynamic / material / vim), Theme '
     '(themed{} перекрашивает View на месте при смене темы), DSL (vbox/hbox/text/add, Type — '
     'типографика), Screen + Navigator (стек, анимация, свайп назад на весь экран, '
     'shouldCompleteSwipeBack), оверлеи OverlayHost (Sheet, Dialog, PopupMenu, confirm/choose/'
     'prompt), Insets (insetsPadding). Каркас: ui/App (фазы LOADING/SERVER/WELCOME/AUTH/MAIN, '
     'deep-link, «Поделиться», ActivityResult и разрешения по месту), оболочки PhoneShell '
     '(HomeScreen с нижней панелью) и TabletShell (rail с папками, колонка списка, правая панель '
     'вложений чата, модальные экраны); AppScreen.dest + screenFor(dest) — каждый Dest '
     'отображается View-экраном, стек сохраняется ключами Dest.encode. Экраны: ui/chats '
     '(лента чатов на RecyclerView, свайп папок), ui/chat (ChatScreen, ChatTimeline, MessageView '
     'с пузырями и медиа, Composer/RichInput — системный EditText, запись голосовых и кружков, '
     'MessageMenu, AttachSheet/AttachPreview, MessagePanel эмодзи/стикеры/GIF, MediaViewer с '
     'зумом, PhotoEditor, CommentsScreen, ChatMediaPane), ui/settings, ui/profile, ui/search, '
     'ui/newchat, ui/stickers (StickersScreen, StickerPackScreen, окно пака, StickerEditorScreen), '
     'ui/auth, ui/AppDialogs (обновление, сертификат, запрос уведомлений). Чистая логика из '
     'старых Compose-файлов вынесена в ui/*.kt без изменений (тесты прежние). Иконки — 105 '
     'векторных ic_* (scripts/gen_android_icons.py). Снимки экранов в JVM — Robolectric '
     '(testDebugUnitTest -Psnapshots=1). #261 (правки первой сборки): шапка не уходит под '
     'статус-бар (insets при добавлении экрана), свайп папок с порогом ¼ ширины и анимацией, '
     'очередь исходящих отправляется при появлении сети (registerDefaultNetworkCallback → '
     'repo.flush) и строго по порядку, поле ввода очищается сразу после отправки, статус '
     '«Соединение…/Обновление…» и полоса загрузки в шапке чата, мин. ширина пузыря с ответом '
     '190 dp (пост — 220 dp), посты канала не растягиваются: колонка аватарки и L-линия '
     'иерархии к «Комментариям» под постом, «Кто прочитал» → «Просмотры», меню реакций — полоса '
     'со свайпом и полная сетка (~50 эмодзи) + экран выбора быстрого набора (SettingsStore.'
     'reactionSet, Dest.ReactionSettings). Бэкенд и контракт API не менялись.')

d['changelog'].append({
    'id': 'changelog_253_views_redesign',
    'at': '2026-12-22 12:00:00',
    'kind': 'feat',
    'text': 'Новый дизайн Android и уход с Jetpack Compose (#253) + правки первой тестовой '
            'сборки (#261): весь интерфейс переписан на классические View со своим UI-китом '
            '(состояние, палитры-токены, DSL, навигатор со свайпом назад, листы/диалоги/меню), '
            'раскладки телефона и планшета по макету, лента чатов и чат на RecyclerView; '
            'Compose и мосты удалены полностью. Исправлено по тестовой сборке: шапка под '
            'статус-баром, свайп папок короче и с анимацией, отправка очереди при появлении '
            'сети по порядку, очистка поля ввода сразу, индикатор соединения в чате, '
            'минимальная ширина пузыря с ответом, посты канала с линией к комментариям, '
            '«Просмотры» вместо «Кто прочитал», реакции со свайпом, полной сеткой и настройкой '
            'набора. Бэкенд и контракт API не менялись.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
