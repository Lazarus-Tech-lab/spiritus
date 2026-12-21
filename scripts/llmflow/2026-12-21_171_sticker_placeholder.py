"""#171: Стикеры: заглушка при загрузке и понятная ошибка с повтором, имя файла больше нигде не показывается (#171)."""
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

note('arch_client', '#171: стикер без имени файла во всех местах — при ошибке загрузки в пузыре StickerLoadError (значок + «Нажмите, чтобы повторить», тап перезапускает загрузку) вместо вечного скелетона; сообщение со stickerId без вложения — плашка загрузки (StickerPlaceholder); в результатах поиска по чату и в списке медиа профиля чата вместо имени файла стикера — «Стикер».')

d['changelog'].append({
    'id': 'changelog_171_sticker_placeholder',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Стикеры: заглушка при загрузке и понятная ошибка с повтором, имя файла больше нигде не показывается (#171).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
