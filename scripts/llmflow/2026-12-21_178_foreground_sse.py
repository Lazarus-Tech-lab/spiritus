"""#178: Можно отключить «Фоновое соединение» без потери живого чата: пока приложение открыто, сообщения и статусы приходят сразу"""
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

note('arch_client', '#178: без фонового соединения (daemonEnabled = false) SSE-поток больше не пропадает целиком — MainViewModel держит его в процессе, пока приложение на экране (syncInAppSse: старт на onAppForeground/входе, остановка через 30 с после ухода в фон, при выходе/смене сервера), события идут в SseHub как от демона: новые сообщения, «печатает…», прочтения, синхронизация между устройствами. Раньше поток жил только в SseDaemonService. В фоне — UnifiedPush (нужен дистрибьютор). Подсказка у переключателя объясняет режимы.')

d['changelog'].append({
    'id': 'changelog_178_foreground_sse',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Можно отключить «Фоновое соединение» без потери живого чата: пока приложение открыто, сообщения и статусы приходят сразу, в фоне — через UnifiedPush; постоянного уведомления нет (#178).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
