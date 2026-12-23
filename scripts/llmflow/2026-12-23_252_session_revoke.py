"""#252: завершённая на другом устройстве сессия работала до истечения refresh-токена.

Бэкенд: access JWT stateless (25 мин), SSE-поток — долгое соединение. Теперь spiritus-app
JwtAuthenticationFilter проверяет sid через SessionStatusCache (user_sessions, кэш 30 с, сброс при
отзыве/выходе) — отозванная сессия сразу получает 401; spiritus-notification: тот же кэш при
подключении к /api/events/stream и закрытие потоков отозванной сессии на heartbeat (~60 с),
минимальная сущность user_sessions (id, expires_at, revoked_at). Android при 401 обновляет токен,
получает отказ и выходит — без изменений.
"""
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

note('arch_auth', '#252: JWT-фильтр проверяет sid access-токена через SessionStatusCache (user_sessions, кэш 30 с, '
                  'сброс при отзыве/выходе) — отозванная сессия сразу получает 401, а не живёт до конца TTL.')
note('arch_ctrl_auth', '#252: DELETE /api/auth/sessions/{id}, logout, logout-all сбрасывают кэш статуса сессий — отзыв действует сразу.')
note('arch_worker_notification', '#252: SSE — подключение отозванной сессии отклоняется (SessionStatusCache по user_sessions), '
                                 'открытые потоки отозванной сессии закрываются на heartbeat (~60 с); AuthenticatedUser несёт sessionId.')
d['changelog'].append({'id': 'changelog_252_session_revoke', 'at': '2026-12-23 07:00:00', 'kind': 'fix',
                       'text': 'Завершённая на другом устройстве сессия перестаёт работать сразу (запросы — 401, поток событий '
                               'закрывается в течение минуты), а не после истечения refresh-токена (#252).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
