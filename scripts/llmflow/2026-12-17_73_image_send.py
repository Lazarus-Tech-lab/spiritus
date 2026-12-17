"""#73: картинка в чате — превью при отправке с прогрессом и отменой, рендер без пустого бабла."""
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

note('arch_client', 'Android (#73): отправка изображения показывает локальное превью сразу в ленте с прогрессом загрузки и кнопкой отмены (отмена рвёт и сетевой запрос — execute стал отменяемым, ProgressRequestBody считает байты); RemoteImage в медиа-бабле резервирует 4:3 до загрузки и показывает индикатор/ошибку вместо пустого плоского бабла.')

d['changelog'].append({'id': 'changelog_73_image_send', 'at': '2026-12-17 03:00:00', 'kind': 'fix',
    'text': 'Android 1.11.7 (#73): при отправке картинки в ленте сразу появляется оптимистичное превью из локального файла с прогрессом загрузки (ProgressRequestBody) и кнопкой отмены; отмена гасит корутину и сетевой вызов (execute отменяем через call.cancel). Медиа-бабл больше не пустой и плоский: RemoteImage до загрузки резервирует пропорции (4:3, если неизвестны), показывает прогресс и ошибку загрузки. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
