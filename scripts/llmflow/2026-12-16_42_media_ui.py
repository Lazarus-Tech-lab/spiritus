"""#42: медиа-превью в списке чатов, без ⋮ на медиа, остановка плееров при новой записи."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client', 'Android (#42): превью последнего сообщения в списке чатов по типу медиа (голосовое с длительностью, видеосообщение, фото, видео, стикер, имя файла только у документов); ⋮ убраны со всех медиа-вложений — «Сохранить»/«Открыть» переехали в меню сообщения по долгому нажатию; начало записи голосового гасит плееры (общий VoicePlayback) и сбрасывает автовоспроизведение, последнее голосовое больше не остаётся в режиме автозапуска.')

d['changelog'].append({'id': 'changelog_42_media_ui', 'at': '2026-12-17 00:30:00', 'kind': 'fix',
    'text': 'Android 1.11.6 (#42): список чатов показывает превью по типу медиа (🎤 голосовое 0:12, 📹 видеосообщение, 🖼 фото, 📹 видео, стикер; 📎 имя — только у документов) вместо имени файла; ⋮ убраны у голосовых, кружков, стикеров, картинок и видео — сохранение/открытие в меню сообщения; старт записи останавливает плееры и не запускает предыдущее голосовое (сброс автовоспроизведения). Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
