"""#308: свайп назад из диалога с открытой клавиатурой не закрывал её.

Android: Navigator.remove (верхний экран) и начало свайпа назад вызывают hideKeyboard — как push (#302).
"""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' #308: уход с экрана («Назад», свайп назад — с начала жеста) убирает клавиатуру.'
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_308_keyboard_swipe_back', 'at': '2026-12-23 17:00:00', 'kind': 'fix',
                       'text': 'Свайп назад из чата с открытой клавиатурой теперь закрывает её (#308).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
