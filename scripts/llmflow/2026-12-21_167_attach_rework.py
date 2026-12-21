"""#167: Предпросмотр вложений: листание свайпом, исключение медиа из отправки, длительность видео и выделение долгим нажатием в """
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

note('arch_client', '#167 (частично): AttachPreviewDialog — листание медиа свайпом (HorizontalPager, синхронно с лентой миниатюр) и кружок выбора в углу: медиа можно исключить из отправки (минимум одно остаётся), onSend получает выбранные; галерея (AttachSheet) показывает длительность видео (MediaStore duration, API 29+, formatGalleryDuration) и выделяет медиа долгим нажатием. Не сделано: редактор изображений, «отправить как файлы» отдельным видом вложения (в диалоге остаётся флажок «без сжатия»), обрезка видео.')

d['changelog'].append({
    'id': 'changelog_167_attach_rework',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Предпросмотр вложений: листание свайпом, исключение медиа из отправки, длительность видео и выделение долгим нажатием в галерее (#167, частично).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
