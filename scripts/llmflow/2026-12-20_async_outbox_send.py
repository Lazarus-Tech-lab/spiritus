"""Асинхронная очередь отправки: строка отправляется, не дожидаясь чужих загрузок.

ChatRepository: вместо общего flushMutex — claim строки (inFlight): enqueue
отправляет свою строку сразу, параллельно с уже идущей загрузкой файла другого
сообщения; flush() (воркер) обходит очередь по порядку, занятые enqueue-отправкой
строки пропускает (страховка — clientNonce на сервере).

ChatScreens: Composer привязан к textSending (отправка текста), а не к общему
sending — кнопка отправки активна, пока грузятся вложения/голосовое; панели и
диалоги используют sending как раньше.

OutboxWorker: CancellationException не глотается runCatching (отмена процесса).
"""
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

note('arch_client',
     'Асинхронная очередь: отправка строки идёт под claim (inFlight) вместо общего '
     'flushMutex — enqueue отправляет своё сообщение, не дожидаясь чужих загрузок (текст '
     'уходит, пока грузится файл); воркер обходит очередь по порядку и пропускает занятые '
     'строки. Composer управляется textSending (не общим sending) — кнопка отправки активна '
     'во время загрузки вложений/голосового. OutboxWorker не глотает CancellationException.')

d['changelog'].append({
    'id': 'changelog_async_outbox_send',
    'at': '2026-12-20 09:25:00',
    'kind': 'fix',
    'text': 'Асинхронная очередь отправки: пока грузится файл, можно поставить в очередь и '
            'отправить следующее сообщение. ChatRepository — claim строки вместо общего '
            'flushMutex (enqueue отправляет свою строку параллельно чужим загрузкам, воркер '
            'пропускает занятые); Composer привязан к textSending — кнопка отправки не '
            'блокируется во время загрузки вложений и голосового. OutboxWorker больше не '
            'глотает CancellationException. Проверка: testDebugUnitTest + assembleDebug.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
