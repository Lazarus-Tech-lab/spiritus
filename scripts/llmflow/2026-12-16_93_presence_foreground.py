"""#93: presence «в сети» держит только передний план, а не фоновый SSE-демон."""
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

# #93: online ставит только клиент на переднем плане; SSE-демон presence не держит.
note('arch_client', 'Android/#93: presence ставит только клиент на переднем плане (POST /api/users/me/presence раз в ~60 с, DELETE при уходе в фон) — фоновый SSE-демон его больше не держит, и «в сети» не горит при свёрнутом приложении; веб шлёт то же по видимости вкладки.')
note('arch_ctrl_user', 'POST/DELETE /api/users/me/presence (#93): продлить online / снять его и записать lastSeenAt.')
note('arch_svc_user', 'clearPresence (#93): удалить presence-ключ и записать lastSeenAt; touchPresence продлевает ключ по пингу клиента на переднем плане.')
note('arch_cache', 'presence:{userId} (TTL ~150 с) продлевает клиент на переднем плане (#93); SSE-heartbeat ключ больше не трогает.')
note('arch_svc_events', 'SSE-хаб presence не держит (#93): подписка и heartbeat не трогают presence-ключ; при отключении последней подписки пишется только lastSeenAt как страховка.')

d['changelog'].append({'id': 'changelog_93_presence_foreground', 'at': '2026-12-16 21:00:00', 'kind': 'fix',
    'text': 'Android/Web (#93): статус «в сети» больше не горит при свёрнутом приложении. presence перестал зависеть от SSE-подписки (её держит фоновый демон Android): online ставит клиент на переднем плане (POST /api/users/me/presence, TTL ~150 с, раз в ~60 с) и снимает при уходе в фон (DELETE, сервер пишет lastSeenAt); SSE-хаб presence не трогает, на disconnect остаётся только запись lastSeenAt. Демон продолжает слушать сообщения. Бэкенд 1.10.0, Android 1.11.3.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
