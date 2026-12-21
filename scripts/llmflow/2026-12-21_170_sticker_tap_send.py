"""#170: Тап по стикеру в окне пака отправляет его в чат (#170, часть: отправка из пака)."""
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

note('arch_client', '#170: окно стикерпака в чате (StickerPackSheet) — параметр onSendSticker: тап по стикеру отправляет его и закрывает окно (в SECRET-чатах отключено); отправка вынесена в ChatScreen.sendStickerById и используется и панелью стикеров. Лента паков (п. 5) не сделана.')

d['changelog'].append({
    'id': 'changelog_170_sticker_tap_send',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Тап по стикеру в окне пака отправляет его в чат (#170, часть: отправка из пака).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
