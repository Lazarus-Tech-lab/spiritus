"""#243: Поле ввода показывает форматирование сразу — без служебных символов; системные проверка правописания и откат автокоррекции (#243)."""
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

note('arch_client', "#243: поле ввода — системный EditText (ui/RichComposer.kt: RichEditText, RichComposerState, ComposerStyle, RichTextField) вместо Compose BasicTextField: стили span'ами без маркеров, меню выделения ⋮ (жирный…ссылка, «Обычный»), медиа с клавиатуры через InputConnectionCompat, вставка без чужих стилей, хоткеи; на сервер — разметка TextStyles через core/RichMarkdown (toMarkdown/fromMarkdown/toggle). Правописание и откат автокоррекции — системные; SpellCheck/AutoCorrect/SelectionToolbar/TextFormat удалены. Правка сообщения — тот же RichTextField. Android 1.23.0.")

d['changelog'].append({
    'id': 'changelog_243_rich_composer',
    'at': '2026-12-21 22:38:39',
    'kind': 'feat',
    'text': 'Поле ввода показывает форматирование сразу — без служебных символов; системные проверка правописания и откат автокоррекции (#243).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
