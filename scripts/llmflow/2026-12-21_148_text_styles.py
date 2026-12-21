"""#148 (A19): стили текста в сообщениях — жирный/курсив/подчёркнутый/зачёркнутый/моно/код/спойлер/цитата + ссылки.

Android (клиент, бэкенд и контракт API не менялись): чистый парсер разметки
core/TextStyles.kt (Markdown-стили + TDLib-спойлер `||..||` + цитаты `> ` + `[текст](url)`
и автоссылки; индексы span'ов по тексту без маркеров), вставка стилей в поле ввода
core/TextFormatOps.kt + меню форматирования ui/TextFormat.kt (кнопка рядом с 📎,
диалог «Добавить ссылку», хоткеи Ctrl/Cmd+B/I/U, Ctrl+Shift+X/M/P, Ctrl+K),
рендер в ленте ui/ChatMentions.kt (стили, подложка цитаты, спойлер спрятан до тапа,
тап по ссылке открывает браузер, тап по коду копирует), превью без маркеров
(список чатов, ответ, поиск, уведомления, комментарии, «Ссылки»). Строки в
strings_textformat.xml (обе локали). Версия Android 1.20.0 → 1.21.0 (versionCode 37 → 38).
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
     '#148 (A19): стили текста сообщений (Android, контракт не менялся). Чистый парсер '
     'core/TextStyles.kt: `**жирный**`, `__курсив__`, `<u>…</u>`, `~~зачёркнутый~~`, `` `код` ``, '
     'блок ` ```lang…``` ` (язык отбрасывается, подсветки синтаксиса пока нет), спойлер `||…||`, '
     'цитата `> ` в начале строки (соседние строки — один блок), `[текст](url)` и автоссылки '
     'http(s); ParsedText.plain — текст без маркеров, StyleSpan/QuoteRange — индексы по нему, '
     'незакрытый маркер закрывается концом строки, маркер без слова после него — литерал. '
     'Вставка стилей: core/TextFormatOps.kt (wrap/prefixLines/link → TextPatch для '
     'TextFieldState.edit) и ui/TextFormat.kt — кнопка форматирования в поле ввода (меню из 9 '
     'пунктов + диалог «Добавить ссылку»), хоткеи Modifier.formatShortcuts (Ctrl/Cmd+B/I/U, '
     'Ctrl+Shift+X/M/P, Ctrl+K) перехватываются до текстового поля. Рендер в ленте — '
     'ui/ChatMentions.kt MessageBodyText: SpanStyle по kind-ам (жирный/курсив/подчёркнутый/'
     'зачёркнутый комбинируются, код — моно на подложке, цитата — подложка по строкам, ссылка — '
     'акцент+подчёркивание, спойлер спрятан до тапа: прозрачный текст на подложке, тап раскрывает), '
     'тап по ссылке открывает Intent.ACTION_VIEW, тап по коду копирует в буфер обмена, @ник — '
     'профиль (#27 поверх разобранного текста). Превью без маркеров через TextStyles.strip: '
     'список чатов, цитата ответа, поиск в чате (и фильтр по plain), уведомления, закреплённое '
     'сообщение, комментарии, вкладка «Ссылки», копирование сообщения. Строки — '
     'strings_textformat.xml (обе локали). Версия Android 1.20.0 → 1.21.0 (versionCode 37 → 38); '
     'бэкенд и контракт API не менялись.')

d['changelog'].append({
    'id': 'changelog_148_text_styles',
    'at': '2026-12-21 18:00:00',
    'kind': 'feat',
    'text': 'Стили текста в сообщениях (#148, A19), Android 1.21.0: жирный, курсив, '
            'подчёркнутый, зачёркнутый, моноширинный, блок кода, спойлер и цитата — разметка '
            'в духе Markdown/TDLib, плюс гиперссылки на слово или фразу. В поле ввода — кнопка '
            'форматирования (выделить → стиль) и хоткеи Ctrl/Cmd+B/I/U, Ctrl+Shift+X/M/P, '
            'Ctrl+K; цитата помечает каждую строку выделения. В ленте разметка рисуется '
            'Стилями (спойлер спрятан до тапа, длинные цитаты — подложкой, тап по ссылке '
            'открывает браузер, тап по коду копирует текст), а превью в списке чатов, ответе, '
            'поиске, уведомлениях и комментариях показывают текст без маркеров. Бэкенд и '
            'контракт API не менялись.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
