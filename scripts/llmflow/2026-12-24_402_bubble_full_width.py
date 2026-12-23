"""#402: Пузыри: цитата ответа и текст расшифровки голосового — на всю ширину пузыря."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#402: BubbleColumn.stretchAlso — плашка ответа (reply) дотягивается до ширины пузыря, как текст со временем (#286); VoiceView вертикальный: сверху кнопка и волна, расшифровка — под ними на всю ширину (раньше в колонке 160 dp справа от кнопки)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_402_bubble_full_width', 'at': '2026-12-24 11:30:00', 'kind': 'fix',
                       'text': "Пузыри: цитата ответа и текст расшифровки голосового — на всю ширину пузыря."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
