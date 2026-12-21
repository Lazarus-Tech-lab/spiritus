"""#177: Кружок: смена камеры во время записи не теряет уже записанное (persistent recording + перепривязка того же VideoCapture,"""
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

note('arch_client', '#177/#176: запись кружка — asPersistentRecording (CameraX 1.4.1, ExperimentalPersistentRecording): смена камеры во время записи больше не останавливает и не удаляет запись, bindCamera переиспользует тот же VideoCapture; pinch-zoom по превью кружка через CameraControl.setZoomRatio (VideoNoteRecorderState.pinchZoom, detectTransformGestures), зум сбрасывается при перепривязке камеры.')

d['changelog'].append({
    'id': 'changelog_177_circle_zoom_switch',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Кружок: смена камеры во время записи не теряет уже записанное (persistent recording + перепривязка того же VideoCapture, #176) и pinch-zoom на превью (#177).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
