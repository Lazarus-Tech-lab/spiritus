"""#48: синхронизация профиля и чатов между устройствами — backend 1.6.0, Android 1.8.0."""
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

g = d['diagrams'][0]
nodes = {n['id']: n for n in g['nodes']}

def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_queue', 'Плюс привязка user.# к той же очереди chat-events (#48): user.updated идёт ключом user.user.updated; декларация очереди не менялась, привязка добавлена в обоих модулях.')
note('arch_worker_notification', 'Новые типы (#48): message.created — только автору (другие устройства; получатели уже узнали через notification.created); chat.updated — участникам; user.updated (chatId=null) — самому пользователю и собеседникам по общим чатам (ChatParticipantReader.findCoParticipantUserIds).')
note('arch_ctrl_events', 'Плюс message.created (только автору), chat.updated и user.updated (#48) — payload {type, chatId, actorId, messageId, at}, у user.updated chatId=null.')
note('arch_svc_user', '#48: после коммита — лёгкое user.updated при смене displayName/statusText/аватарки и CRUD папок чатов; назначение чата в папку — chat.updated.')
note('arch_svc_chat', '#48: после коммита — лёгкое chat.updated при создании чата (DIRECT/SECRET только при фактическом создании), добавлении/удалении участника, смене роли и настройках канала.')
note('arch_svc_message', '#48: при отправке/пересылке — дополнительно ChatEvent message.created (chatId, senderId, messageId) для других устройств автора.')
note('arch_client', 'Android 1.8.0 (#48): по message.created лента подтягивает своё сообщение с другого устройства (дубликат отсекается по id), по chat.updated/user.updated перечитываются чат и список, свой user.updated — профиль через VM; страховка — foregroundTick из MainActivity.onStart (профиль/список/лента при возврате на передний план) и перечитывание при (пере)подключении SSE; ParticipantResponse.updatedAt сбрасывает кэш аватарки в списке и шапке.')

# DTO: ParticipantResponse.updatedAt (#48)
c = next(x for x in d['saved_services'] if x['id'] == 'dto_chat_response')
if 'User.updatedAt' not in c['props']['dto_fields']:
    c['props']['dto_fields'] += ['User.updatedAt']
c['props']['notes'] = c['props']['notes'].rstrip() + ' Участники несут User.updatedAt (#48) — версия для сброса кэша аватарки на Android.'
c['version'] += 1
bumped['dto_chat_response'] = c['version']

c = next(x for x in d['saved_services'] if x['id'] == 'comp_notifications_sse')
c['effects'] += ['SSE message.created/chat.updated/user.updated (#48): свои сообщения и профиль с других устройств, изменения списка чатов']
c['version'] += 1
bumped['comp_notifications_sse'] = c['version']

d['changelog'].append({'id': 'changelog_48_device_sync', 'at': '2026-12-15 19:40:00', 'kind': 'feature',
    'text': 'Бэкенд 1.6.0 / Android 1.8.0 (#48): синхронизация между устройствами одного аккаунта — лёгкие события user.updated (профиль/аватарка/папки; автор + собеседники), chat.updated (создание чата, участники, роли, настройки канала, папка чата) и message.created (только автору — его другие устройства) через очередь chat-events без записи в БД; ParticipantResponse.updatedAt для сброса кэша аватарки. Android: лента/список/профиль перечитываются по событиям, плюс обновление при возврате на передний план и переподключении SSE.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
