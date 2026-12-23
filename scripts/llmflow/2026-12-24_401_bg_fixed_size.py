"""#401: Фон чата: опция «По размеру экрана» — при открытой клавиатуре фон не сжимается, а обрезается снизу."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#401: ChatBackgroundSpec.fixed — фон «по размеру экрана»: BackgroundView запоминает наибольшую высоту при текущей ширине и в onMeasure меряет картинку на неё (от верхнего края, низ обрезается), градиент считается по той же высоте — при открытой клавиатуре фон не сжимается. Переключатель «По размеру экрана» в ChatBackgroundScreen; поле в JSON пишется только при true."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_401_bg_fixed_size', 'at': '2026-12-24 11:00:00', 'kind': 'feature',
                       'text': "Фон чата: опция «По размеру экрана» — при открытой клавиатуре фон не сжимается, а обрезается снизу."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
