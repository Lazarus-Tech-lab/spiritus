"""#6: техобслуживание Android-сборки — Gradle 8.11.1, AGP 8.7.3, compileSdk 35, R8 в release. Android 1.5.1."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' Android 1.5.1 (#6): сборка Gradle 8.11.1 / AGP 8.7.3 / compileSdk 35, release с R8 (минификация + сжатие ресурсов,'
    ' правила в proguard-rules.pro). targetSdk остаётся 34 до #11: на Android 15 сервис dataSync (SSE-демон) ограничен 6 ч в сутки.')
n['template_version'] = int(n['template_version']) + 1
d['changelog'].append({'id': 'changelog_6_maintenance', 'at': '2026-12-15 23:30:00', 'kind': 'maintenance',
    'text': 'Android 1.5.1 (#6): Gradle 8.11.1, AGP 8.7.3, compileSdk 35, R8 в release (APK ~3 МБ вместо ~20). targetSdk 35 и свой keystore — отложены (#11 / владелец).'})
save(LF, d)
m = load(MF)
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
