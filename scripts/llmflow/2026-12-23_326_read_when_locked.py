"""#326: сообщения отмечались прочитанными при заблокированном телефоне, если был открыт диалог.

Android: ChatTimeline.markReadUpTo — только при ReadGate.canRead (чат на экране, приложение на переднем плане,
экран включён и не заблокирован); иначе отметка откладывается и досылается при возврате (onShown, foregroundTick).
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
n['notes'] = (n.get('notes') or '').rstrip() + (' #326: прочтение отмечается, только если пользователь видит чат '
              '(ReadGate: экран чата показан, приложение на переднем плане, экран включён и не заблокирован); иначе — '
              'отложенная отметка, досылается при возврате.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_326_read_when_locked', 'at': '2026-12-23 16:30:00', 'kind': 'fix',
                       'text': 'Сообщения больше не отмечаются прочитанными, когда телефон заблокирован или приложение свёрнуто (#326).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
