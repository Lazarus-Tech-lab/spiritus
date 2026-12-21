"""#165: Просмотрщик медиа: свайп вниз закрывает (#165) и виден индикатор загрузки/ошибки, пока открывается картинка (#164). Реал"""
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

note('arch_client', '#165/#164: MediaViewer — вертикальный свайп закрывает просмотр (detectVerticalDragGestures на корне, порог 120 dp, фон гаснет, картинка уезжает; при зуме отключён, чтобы не мешать панорамированию); RemoteImage получил indicatorOnDark — пока нет картинки в просмотрщике виден белый индикатор загрузки или значок ошибки.')

d['changelog'].append({
    'id': 'changelog_165_viewer_swipe_down',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Просмотрщик медиа: свайп вниз закрывает (#165) и виден индикатор загрузки/ошибки, пока открывается картинка (#164). Реального процента загрузки нет — api.downloadBytes не отдаёт прогресс.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
