"""#231: Исправлен краш при вводе эмодзи на Samsung; рост поля ввода больше не прокручивает чат вниз (#231, #232)."""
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

note('arch_client', '#231: SpellCheckState.onGetSentenceSuggestions устойчив к null-элементам массива (Samsung, текст с эмодзи) и к любым исключениям разбора — раньше NPE в системном колбэке ронял приложение. #232: прокрутка при клавиатуре определяется по высоте содержимого экрана под imePadding (onSizeChanged), а не по высоте ленты: рост поля ввода/низа больше не прыгает к последнему сообщению; если пользователь у самого низа — лента сдвигается на прирост (последнее сообщение видно), иначе позиция не меняется. Android 1.22.1.')

d['changelog'].append({
    'id': 'changelog_231_spellcheck_crash_scroll',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Исправлен краш при вводе эмодзи на Samsung; рост поля ввода больше не прокручивает чат вниз (#231, #232).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
