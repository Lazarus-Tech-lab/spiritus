"""#365: В полноэкранном просмотре фото тап прячет элементы управления, строку состояния и навигацию; второй тап возвращает (#365)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#365: полноэкранное фото (и история аватарок) — тап прячет счётчик/кнопки и системные полосы (ViewerChrome, WindowInsetsControllerCompat, вытягиваются свайпом), второй тап — возвращает; двойной тап — по-прежнему зум."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_365_viewer_tap_hide', 'at': '2026-12-24 02:10:00', 'kind': 'feature',
                       'text': "В полноэкранном просмотре фото тап прячет элементы управления, строку состояния и навигацию; второй тап возвращает (#365)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
