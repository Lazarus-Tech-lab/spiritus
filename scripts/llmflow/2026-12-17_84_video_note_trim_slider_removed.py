"""#84: из оверлея кружка убран нижний слайдер обрезки."""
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
    ' Нижний слайдер обрезки из оверлея кружка убран: остаётся только перемотка предпросмотра, '
    'кружок отправляется целиком (trimStart/trimEnd остаются по умолчанию 0..1).').strip()
n['template_version'] = int(n['template_version']) + 1
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_84_video_note_trim_slider_removed', 'at': '2026-12-17 11:00:00', 'kind': 'refactor',
    'text': 'Android 1.11.9 (#84): из оверлея предпросмотра кружка убран нижний слайдер обрезки (RangeSlider) — остаётся только слайдер перемотки; кружок отправляется целиком.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
