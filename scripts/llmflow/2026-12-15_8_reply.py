"""#8: ответ на сообщение (reply) — backend 1.4.0 (V7), Android 1.6.0."""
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

# Таблица и сущность
t = next(x for x in d['db_schema_diagram']['nodes'] if x['id'] == 'table_messages')
t['db_columns'].append({'name': 'reply_to_message_id', 'type': 'uuid', 'primary_key': False, 'nullable': True,
                        'references': 'messages.id (ON DELETE SET NULL)'})
t['notes'] = t['notes'].rstrip() + ' reply_to_message_id — ответ на сообщение того же чата (V7, #8), частичный индекс; при физическом удалении цели — NULL.'
t['template_version'] = int(t['template_version']) + 1
bumped['table_messages'] = t['template_version']
e = next(x for x in d['entities'] if x['id'] == 'entity_message')
e['fields'].append({'name': 'replyToMessageId', 'type': 'UUID'})
bumped['entity_message'] = el['entity_message']['expected_version'] + 1

# Узлы архитектуры
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
def note(nid, text):
    n = nodes[nid]
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']
note('arch_dom_message', 'replyToMessageId (#8) — ответ на сообщение; отличается от parentMessageId (комментарий к посту).')
note('arch_repo_message', 'Хранит reply_to_message_id (V7).')
svc = nodes['arch_svc_message']
for meth in svc['methods']:
    if meth['name'] == 'sendMessage':
        meth['description'] = meth['description'].rstrip() + (
            ' replyToMessageId (#8): цель — живое (не удалённое, не истёкшее) сообщение этого же чата и той же ветки'
            ' (в комментариях — комментарий того же поста), иначе 404/400. В SECRET разрешён.')
svc['methods'].append({'id': 'meth_msg_reply_target', 'name': 'findReplyTarget', 'kind': 'text',
    'description': 'Цитата для ответа: сообщение по replyToMessageId того же чата, если оно ещё есть (удалённое — как есть, клиент покажет «Сообщение удалено»; истёкшее SECRET — пусто).',
    'steps': [], 'links': []})
note('arch_svc_message', 'Ответы на сообщения (#8).')
note('arch_ctrl_message', 'POST messages принимает replyToMessageId; MessageResponse несёт replyToMessageId и replyTo {id, senderId, senderDisplayName, body, nonce, kind, deleted}.')
note('arch_client', 'Android 1.6.0 (#8): свайп влево по сообщению или «Ответить» в меню — панель над полем ввода; цитата в пузыре, тап — прокрутка к оригиналу; в SECRET цитата расшифровывается своим nonce.')

# DTO
for cid, fields, text in [
    ('dto_send_message_request', ['Message.replyToMessageId'], ' replyToMessageId — ответ на сообщение (#8).'),
    ('dto_message_response', ['Message.replyToMessageId', 'ReplyPreview'],
     ' replyToMessageId + replyTo (ReplyPreview: id, senderId, senderDisplayName, body, nonce, kind первого вложения, deleted) — цитата ответа (#8); у удалённого сообщения replyTo=null.'),
]:
    c = next(x for x in d['saved_services'] if x['id'] == cid)
    c['props']['dto_fields'] += fields
    c['props']['notes'] = c['props']['notes'].rstrip() + text
    c['version'] += 1
    bumped[cid] = c['version']
c = next(x for x in d['saved_services'] if x['id'] == 'comp_message_exchange')
c['effects'].append('Ответ на сообщение: replyToMessageId + цитата replyTo в ответе (#8)')
c['version'] += 1
bumped['comp_message_exchange'] = c['version']

d['changelog'].append({'id': 'changelog_8_reply', 'at': '2026-12-16 00:30:00', 'kind': 'feature',
    'text': 'Бэкенд 1.4.0 / Android 1.6.0 (#8): ответ на сообщение — колонка messages.reply_to_message_id (V7), replyToMessageId в SendMessageRequest, replyTo-цитата в MessageResponse; на Android свайп влево, панель ответа, цитата в пузыре с переходом к оригиналу.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
