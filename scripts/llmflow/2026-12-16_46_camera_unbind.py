"""#46: камера больше не остаётся занятой после записи кружка / ухода с экрана."""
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

# Android-клиент: освобождение камеры записи кружков
note('arch_client', 'Android 1.11.1 (#46): CameraX в записи кружков больше не держит камеру после закрытия оверлея — ProcessCameraProvider отвязывается (unbindAll) при переходе в idle/preview и при уничтожении composable (release), а не остаётся привязанным к lifecycle активити; иначе системный индикатор «камера используется» горел после фото аватарки и выхода с экрана.')

d['changelog'].append({'id': 'changelog_46_camera_unbind', 'at': '2026-12-16 17:00:00', 'kind': 'fix',
    'text': 'Android 1.11.1 (#46): камера оставалась занятой после съёмки аватарки/выхода с экрана записи кружка — ChatRecorders.kt теперь отвязывает ProcessCameraProvider при idle/preview и в release (unbindAll, capture = null); бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
