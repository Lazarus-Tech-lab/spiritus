"""#84: белая гамма слайдеров в оверлее кружка вместо цвета темы (жёлтая полоска)."""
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
    ' Слайдеры оверлея кружка (перемотка и обрезка) используют белую гамму (thumb/active track белые, '
    'inactive — белый 35%) вместо цвета темы: в теме gruvbox жёлтая полоска выглядела инородно на тёмном оверлее.').strip()
n['template_version'] = int(n['template_version']) + 1
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_84_video_note_slider_colors', 'at': '2026-12-17 10:25:00', 'kind': 'fix',
    'text': 'Android 1.11.9 (#84): слайдеры в оверлее кружка (перемотка предпросмотра и диапазон обрезки) в белой гамме вместо цвета темы — убрана жёлтая полоска на тёмном оверлее.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
