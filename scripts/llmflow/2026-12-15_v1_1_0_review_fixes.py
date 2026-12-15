"""Отражает изменения ветки fix/review-stage-0-1 (backend 1.1.0) в spiritus.llmflow и sync.manifest.json."""
import json
import sys

root = sys.argv[1]
LF = root + '/spiritus.llmflow'
MF = root + '/sync.manifest.json'


def load(p):
    return json.loads(open(p, 'rb').read().decode('utf-8'))


def save(p, d):
    out = (json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n')
    open(p, 'wb').write(out.encode('utf-8'))


d = load(LF)
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
db_nodes = {n['id']: n for n in d['db_schema_diagram']['nodes']}
comps = {s['id']: s for s in d['saved_services']}
bumped = {}


def bump_node(n):
    n['template_version'] = n.get('template_version', 1) + 1
    bumped[n['id']] = n['template_version']


def method(node_id, name):
    for m in nodes[node_id]['methods']:
        if m['name'] == name:
            return m
    raise KeyError(name)


# --- MessageService: markRead закрывает уведомления, SECRET нельзя редактировать, удалённые без вложений
method('arch_svc_message', 'markRead')['description'] = (
    'Обновить ChatParticipant.lastReadAt = upTo (или now), идемпотентно — только вперёд. '
    'В той же транзакции пометить прочитанными (is_read=true) уведомления получателя по этому чату '
    'с created_at <= upTo — иначе SSE-снапшот непрочитанных растёт бесконечно.')
method('arch_svc_message', 'editOrDeleteOwn')['description'] = (
    'Редактировать/мягко удалять только свои сообщения; deletedAt, при отдаче у удалённого сообщения '
    'очищаются body, вложения и стикер. Редактирование сообщений SECRET-чата запрещено (400): '
    'правка шифротекста без нового nonce означает повтор nonce в AES-GCM.')
bump_node(nodes['arch_svc_message'])

# --- AttachmentService.getContent: файлы удалённых сообщений не отдаются
method('arch_svc_attachment', 'getContent')['description'] = (
    'Отдать файл, только если текущий пользователь — участник чата сообщения (для канала — подписчик) '
    'и сообщение не удалено (у удалённого — 404); неприкреплённое вложение — только загрузившему.')
bump_node(nodes['arch_svc_attachment'])

# --- Уведомления: ограниченный снапшот + ретенция
n = nodes['arch_svc_notification']
n['methods'].append({
    'id': 'meth_notif_list_unread',
    'name': 'listUnread',
    'kind': 'text',
    'description': 'Снапшот для новой SSE-подписки: только непрочитанные за последние 7 дней, не больше 100, свежие первыми.',
    'steps': [],
    'links': []
})
n['methods'].append({
    'id': 'meth_notif_retention',
    'name': 'purgeOld (NotificationRetentionJob)',
    'kind': 'text',
    'description': 'По расписанию (раз в час) удалять уведомления старше spiritus.notifications.retention-days (по умолчанию 30).',
    'steps': [],
    'links': []
})
bump_node(n)

ev = nodes['arch_svc_events']
for m in ev['methods']:
    if m['name'] == 'subscribe':
        m['description'] = ('Открыть SseEmitter по GET /api/events/stream для текущего пользователя; поставить presence-ключ '
                            'в Redis; сразу отправить connected и ограниченный снимок непрочитанных (NotificationService.listUnread).')
bump_node(ev)

repo = nodes['arch_repo_notification']
repo['notes'] = ('Порт + JPA: сохранение уведомлений, непрочитанные по recipientId (с окном и лимитом для SSE-снапшота), '
                 'удаление старше даты (ретенция). spiritus-app помечает прочитанными при markRead чата.')
bump_node(repo)

dom = nodes['arch_dom_notification']
dom['notes'] = ('recipientId, chatId, messageId (nullable), type=message.created, isRead=false при создании; '
                'isRead=true выставляет markRead чата. Без Spring/JPA.')
bump_node(dom)

t = db_nodes['table_notifications']
t['notes'] = ('Идемпотентность воркера: unique (message_id, recipient_id) для type=message.created. '
              'V5: индекс (recipient_id, chat_id, is_read, created_at) под пометку прочитанными по чату; '
              'бэклог до v5 помечен прочитанным по lastReadAt участников. Ретенция 30 дней.')
bump_node(t)

# --- FFmpeg: вывод процесса сливается
f = nodes['arch_ffmpeg']
f['notes'] = (f['notes'].rstrip('.') + '. Вывод процесса сливается (Redirect.DISCARD): '
              'непрочитанный пайп блокировал ffmpeg до таймаута.')
bump_node(f)

# --- Клиент: TOFU-пиннинг, cleartext только в debug, deep-link из уведомлений
c = nodes['arch_client']
c['notes'] = (c['notes'] + ' Android: TLS проверяется системой, а самоподписанный сертификат своего сервера '
              'закрепляется по SHA-256 при первом подключении (TOFU); смена сертификата обрывает соединение '
              '(PIN_MISMATCH, «Забыть сертификат» в деталях). HTTP в release — только 10.0.2.2/localhost. '
              'Тап по системному уведомлению открывает чат и при запущенном приложении (onNewIntent).')
bump_node(c)

# --- Инфраструктура: порты только на 127.0.0.1, JWT_SECRET обязателен
for nid, extra in [
    ('arch_db', ' Порт PostgreSQL публикуется только на 127.0.0.1 хоста.'),
    ('arch_cache', ' Порт Redis публикуется только на 127.0.0.1 хоста.'),
    ('arch_queue', ' Порты RabbitMQ (AMQP и management) публикуются только на 127.0.0.1 хоста.'),
    ('arch_auth', ' JWT_SECRET обязателен (без публичного дефолта в docker-compose): иначе можно подделать access-токен.'),
]:
    nodes[nid]['notes'] = (nodes[nid].get('notes') or '').rstrip() + extra
    bump_node(nodes[nid])

# --- Версии композитов
for cid in ['comp_message_exchange', 'comp_notifications_sse', 'comp_ffmpeg_adapter']:
    comps[cid]['version'] += 1
    bumped[cid] = comps[cid]['version']
comps['comp_notifications_sse']['effects'].append('Пометка прочитанными при markRead чата; ретенция 30 дней')

d['changelog'].append({
    'id': 'changelog_v1_1_0',
    'at': '2026-12-15 12:00:00',
    'kind': 'fixes_v1_1_0',
    'text': ('Backend 1.1.0 (по ревью docs/REVIEW.md): прочтение чата помечает его уведомления прочитанными, '
             'SSE-снапшот ограничен (7 дней / 100), ретенция уведомлений 30 дней, миграция V5 (индекс + разбор бэклога); '
             'у удалённых сообщений скрываются вложения и не отдаётся их контент; SECRET-сообщения нельзя редактировать; '
             'ffmpeg не зависает на выводе; порты Postgres/Redis/RabbitMQ только на 127.0.0.1, JWT_SECRET обязателен. '
             'Android 1.1.0: TOFU-пиннинг сертификата, HTTP только в debug, тап по уведомлению открывает чат. '
             'Версии: comp_message_exchange v4, comp_notifications_sse v2, comp_ffmpeg_adapter v2, '
             'изменённые узлы архитектуры и table_notifications — +1.')
})
save(LF, d)

m = load(MF)
els = m['intent']['elements']
for eid, ver in bumped.items():
    if eid in els:
        els[eid]['expected_version'] = ver
    else:
        print('нет в манифесте:', eid)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('bumped:', bumped)
