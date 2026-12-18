"""#100: кэширование (cache-first) и статус подключения в шапке списка чатов.

Android 1.13.0 (versionCode 27). Только клиент: новый Room-кэш (core/cache: ChatCache +
CacheDatabase) хранит список чатов, ленту сообщений (≤500 последних на чат) и сведения о чате;
при запуске кэш показывается мгновенно (без спиннера), сеть догоняет фоном и перезаписывает кэш.
При ошибке сети с показанным кэшем ошибка не выводится (тихое обновление при следующей связи).
Стикеры в чате ключуются по stickerId, а не по id снапшота-вложения (тот новый при каждой
отправке) — один стикер качается один раз. Disk-кэш RemoteImage включён и при transformBytes
(хранятся сырые байты, для SECRET это шифротекст — расшифровка заново при показе). «Очистить кэш»
в настройках чистит cacheDir + filesDir/attachments_cache + Room-кэш. В шапке списка чатов —
точка статуса подключения по SseHub.connectionState (подключено/переподключение/нет сети).
Бэкенд не менялся.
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

n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
add = ('Кэширование cache-first (#100, Android 1.13.0): Room-база spiritus_cache.db (core/cache: ChatCache, '
       'CacheDatabase) хранит список чатов (id + порядок + JSON), ленту сообщений каждого чата '
       '(≤500 последних, ORDER BY seq) и сведения о чате для шапки. При запуске кэш показывается мгновенно '
       'без спиннера, сеть догоняет фоном и перезаписывает кэш; при ошибке сети с показанным кэшем ошибка '
       'не выводится — тихое обновление при следующей связи, без кэша — прежний экран ошибки с «Повторить». '
       'Лента: loadInitial читает кэш до сети, loadOlder/fetchNewer/правки/удаления/галочки перезаписывают его. '
       'Стикеры в чате ключуются по stickerId (снапшот-вложение id новое на каждую отправку) — один стикер '
       'скачивается один раз; при старом сервере без stickerId — прежний ключ по id вложения. Disk-кэш '
       'RemoteImage (cacheDir/imgcache) включён и при transformBytes: хранятся сырые байты, расшифровка '
       'SECRET выполняется заново при показе. «Очистить кэш» чистит cacheDir + filesDir/attachments_cache + '
       'Room. В шапке списка чатов — точка статуса подключения по SseHub.connectionState '
       '(CONNECTED зелёная / CONNECTING жёлтая / DISCONNECTED красная, contentDescription в strings_cache).')
n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + add).strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_100_cache_first', 'at': '2026-12-18 14:50:00', 'kind': 'feat',
    'text': 'Android 1.13.0 (#100): cache-first — Room-кэш списка чатов, ленты сообщений (≤500 на чат) '
            'и сведений о чате показывается при запуске мгновенно, сеть догоняет фоном и перезаписывает кэш; '
            'офлайн-ошибки при показанном кэше не выводятся. Стикеры в чате кэшируются по stickerId вместо '
            'id снапшота-вложения (качаются один раз), disk-кэш картинок включён и для трансформаций '
            '(SECRET хранит шифротекст), «Очистить кэш» чистит также attachments_cache и Room. '
            'В шапке списка чатов — точка статуса подключения (SseHub.connectionState). Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
