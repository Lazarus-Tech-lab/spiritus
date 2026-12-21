"""#169: Подсказки стикеров по эмодзи (#169): в редакторе стикера задаётся эмодзи, в чате при вводе одного эмодзи над полем появл"""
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

note('arch_client', '#169: подсказки стикеров по эмодзи — бэкенд уже хранит Sticker.emoji и принимает его при загрузке (миграция не нужна); клиент: поле эмодзи в редакторе стикера (ApiClient.addStickerBytes(emoji)), core/EmojiMatch.singleEmoji (один эмодзи с ZWJ/оттенками/флагами), ui/StickerSuggest.kt (StickerEmojiIndex — индекс эмодзи→стикеры по моим/установленным пакам, TTL 60 с, сброс в notifyStickerPacksChanged; StickerSuggestionsRow над композером, тап отправляет стикер; не в SECRET).')

d['changelog'].append({
    'id': 'changelog_169_sticker_emoji_hints',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Подсказки стикеров по эмодзи (#169): в редакторе стикера задаётся эмодзи, в чате при вводе одного эмодзи над полем появляются подходящие стикеры.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
