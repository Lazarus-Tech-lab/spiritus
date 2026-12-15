"""#4: реалтайм-события чата (правка, удаление, прочтение, «печатает…») — backend 1.3.0, Android 1.4.0."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
bumped = {}
def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

n = nodes['arch_svc_message']
for m in n['methods']:
    if m['name'] == 'editOrDeleteOwn':
        m['description'] = m['description'].rstrip() + ' После коммита публикует ChatEvent message.updated / message.deleted (chatId, actorId, messageId) — без тела.'
    if m['name'] == 'markRead':
        m['description'] = m['description'].rstrip() + ' После коммита публикует ChatEvent chat.read (at = новая граница lastReadAt).'
n['methods'] += [
    {'id': 'meth_msg_get', 'name': 'getMessage', 'kind': 'text',
     'description': 'Одно сообщение чата для участника (не участник — 403, истёкшее SECRET — 404). Клиент подтягивает его по SSE-событию message.updated/deleted.',
     'steps': [], 'links': []},
    {'id': 'meth_msg_typing', 'name': 'typing', 'kind': 'text',
     'description': '«Печатает…»: проверить участника; в канале — только роли с правом писать посты, иначе молча игнорировать. Ничего не хранит, публикует ChatEvent chat.typing сразу (без транзакции).',
     'steps': [], 'links': []},
]
note('arch_svc_message', 'Реалтайм (#4): лёгкие ChatEvent{type, chatId, actorId, messageId, at} через MessageEventPublisher.publishChatEvent, ключ chat.<type>.')
note('arch_ctrl_message', 'GET /api/chats/{chatId}/messages/{messageId} — одно сообщение; POST /api/chats/{chatId}/typing (TypingController) — «печатает…», 204.')
note('arch_queue', 'Плюс очередь chat-events (durable, x-message-ttl 30 с, без DLQ), привязка chat.# к spiritus.events: message.updated, message.deleted, chat.read, chat.typing. Декларация одинакова в app и notification.')
note('arch_worker_notification', 'ChatEventWorker слушает chat-events: ChatEventService рассылает событие онлайн-участникам по SSE под именем type (chat.typing — кроме автора; остальное — и автору, для его других устройств). В БД не пишет; ошибка — событие отбрасывается.')
note('arch_ctrl_events', 'SSE-события кроме notification.created: message.updated, message.deleted, chat.read, chat.typing — payload {type, chatId, actorId, messageId, at}.')
note('arch_client', 'Android 1.4.0 (#4): SseEvent.Chat; лента подтягивает изменённое/удалённое сообщение, на chat.read перечитывает последнюю страницу (галочки), «печатает…» в шапке 6 с после события; своё typing — не чаще раза в 4 с; список чатов не перезагружается на typing.')
c = [x for x in d['saved_services'] if x['id'] == 'comp_notifications_sse'][0]
c['effects'].append('SSE-события чата (message.updated/deleted, chat.read, chat.typing) из очереди chat-events, без записи в БД')
c['version'] += 1
d['changelog'].append({'id': 'changelog_4_realtime_events', 'at': '2026-12-15 22:00:00', 'kind': 'feature',
    'text': 'Бэкенд 1.3.0 / Android 1.4.0 (#4): реалтайм правок, удалений, прочтений и «печатает…» — ChatEvent → RabbitMQ chat.# → chat-events → SSE; GET одного сообщения, POST typing.'})
save(LF, d)
m = load(MF)
for k, v in bumped.items():
    m['intent']['elements'][k]['expected_version'] = v
m['intent']['elements']['comp_notifications_sse']['expected_version'] = c['version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'comp', c['version'], 'spec', m['intent']['project_info']['spec_version'])
