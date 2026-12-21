"""#87: Журнал отладки и «Отправить логи» (#87): файловый лог с ротацией и очисткой секретов, падения процесса, события SSE/push"""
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

note('arch_client', '#87: журнал отладки — core/AppLog (уровни D/I/W/E, файл filesDir/logs/app.log с ротацией 2×512 КБ в отдельном потоке, sanitize вычищает Bearer/токены/длинный base64/e-mail; падения процесса пишутся синхронно обработчиком uncaught), события SSE (connecting/connected/disconnected/ошибка), push (UpReceiver), ошибки API (только статус и код); пункт «Отправить логи» в настройках — файл с заголовком устройства и версии через системное «Поделиться» (FileProvider). Текст сообщений и ключи E2EE не пишутся.')

d['changelog'].append({
    'id': 'changelog_87_app_logs',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Журнал отладки и «Отправить логи» (#87): файловый лог с ротацией и очисткой секретов, падения процесса, события SSE/push/ошибки API; отправка файлом через «Поделиться».'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
