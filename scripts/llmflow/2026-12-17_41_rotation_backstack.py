"""#41: стек навигации переживает поворот экрана — rememberSaveable + MainNavStateSaver."""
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

# #41: навигация (backstack/tab) сохраняется через rememberSaveable + MainNavStateSaver.
note('arch_client', 'Android/#41: навигация (backstack/tab) сохраняется через rememberSaveable + MainNavStateSaver — Dest кодируется в строку «Имя\\u001Fполя», поворот экрана больше не сбрасывает открытый экран; черновик ввода и позиция ленты при этом пересоздаются (отдельная задача).')

d['changelog'].append({'id': 'changelog_41_rotation_backstack', 'at': '2026-12-17 03:30:00', 'kind': 'fix',
    'text': 'Android (#41): поворот экрана больше не выкидывает из открытого чата/профиля/настроек. Стек навигации и вкладка сохраняются через rememberSaveable + MainNavStateSaver (Dest кодируется в строку и обратно); при пересоздании Activity открытый экран остаётся на месте. Черновик ввода и позиция ленты по-прежнему пересоздаются. Android 1.11.7 (versionCode 21).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])