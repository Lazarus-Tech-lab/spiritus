"""#317: подсказки стикеров отключаемые, поиск стикера по смайлику.

Android: SettingsStore.stickerHints + переключатель «Подсказки стикеров» в настройках (ChatScreen не
показывает подсказки, если выключено); EmojiMatch.searchKey/split/stickerMatches — поиск без тона кожи и
вариаций, у стикера несколько эмодзи; StickerEmojiIndex индексирует каждый эмодзи стикера; панель стикеров
ищет по эмодзи в запросе или по ключевым словам эмодзи («сердце» → ❤️) и по названию пака.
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
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' #317: подсказки стикеров отключаются в настройках (SettingsStore.stickerHints); поиск стикера по смайлику — '
    'EmojiMatch.searchKey/split/stickerMatches (без тона кожи и вариаций, несколько эмодзи у стикера), панель стикеров '
    'ищет по эмодзи или ключевым словам эмодзи.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_317_sticker_hints_search', 'at': '2026-12-23 11:00:00', 'kind': 'feat',
                       'text': 'Подсказки стикеров можно выключить в настройках; в панели стикеров — поиск по смайлику (и по словам, «сердце» → ❤️), с учётом тона кожи (#317).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
