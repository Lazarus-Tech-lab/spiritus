"""#84: оверлей записи кружка поверх всего экрана, смена камеры и пересъёмка без выхода, кружки без автоплея, поворот без пересоздания."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = ((n.get('notes') or '').rstrip() +
    ' Оверлей записи/предпросмотра кружка (#84): поверх всего экрана (Box вокруг Scaffold, перехват касаний), '
    'круг под шапкой с отступом, кнопки внизу на прежнем месте; смена камеры во время записи не закрывает оверлей '
    'и не выключает запись (текущий отрезок финализируется, новый начинается на другой камере с 0:00 — ориентация '
    'сенсоров камер разная), «Пересъёмка» из предпросмотра сразу начинает новую запись, слайдер перемотки двигает '
    'позицию MediaPlayer предпросмотра; в ленте кружки не автоплеятся даже без звука (статичный постер до тапа). '
    'MainActivity переживает поворот через android:configChanges (orientation|screenSize|screenLayout|'
    'smallestScreenSize|keyboardHidden) — состояние записи и навигации не сбрасывается.').strip()
n['template_version'] = int(n['template_version']) + 1
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_84_video_note_record_ux', 'at': '2026-12-17 10:10:00', 'kind': 'feature',
    'text': 'Android 1.11.8 (#84): экран записи кружка переведён на полноэкранный оверлей поверх Scaffold с перехватом касаний (фон недоступен), круг под шапкой с отступом, кнопки внизу на прежнем месте. Смена камеры во время записи больше не обрывает запись и не закрывает оверлей: отрезок финализируется, запись продолжается на другой камере с 0:00 (разная ориентация сенсоров). «Пересъёмка» из предпросмотра сразу начинает новую запись. В предпросмотре работает слайдер перемотки (MediaPlayer.seekTo) и обрезка двигает позицию превью. Кружки в ленте больше не автоплеятся без звука: до тапа статичный постер. Поворот экрана не пересоздаёт MainActivity (configChanges), не сбрасывает запись и навигацию.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
