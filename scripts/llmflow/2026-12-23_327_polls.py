"""#327: опросы (один/несколько ответов, анонимные/открытые, проценты) и списки задач.

Бэкенд: polls / poll_options / poll_votes (V20261223_5), PollService (create через MessageService.sendMessage —
текст сообщения = вопрос; vote, toggle, close, voters; сводка батчем на страницу), PollController,
MessageResponse.poll. Android: PollView в пузыре, CreatePollScreen (Dest.CreatePoll), «Опрос» в листе вложений.
Веб: Poll.jsx.
"""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']; edges = d['diagrams'][0]['edges']
node = lambda i: next(x for x in nodes if x['id'] == i)
def bump(i, note):
    n = node(i); n['notes'] = (n.get('notes') or '').rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1; el[i]['expected_version'] = n['template_version']
def add_edge(lst, i, s, t, label, typ='dependency'):
    if not any(e['id'] == i for e in lst):
        lst.append({'id': i, 'source': s, 'target': t, 'type': typ, 'label': label, 'sequence': '', 'cardinality': '', 'branch_kind': '', 'compensates_step': ''})
def add_node(base, nid, label, notes, x, y, kind):
    if any(n['id'] == nid for n in nodes): return
    n = copy.deepcopy(node(base)); n.update(id=nid, label=label, notes=notes, x=x, y=y, template_version=1, endpoints=[], methods=[])
    nodes.append(n); el[nid] = {'element_id': nid, 'kind': kind, 'expected_version': 1, 'expected_files': []}

add_node('arch_svc_message', 'arch_svc_poll', 'PollService',
         '#327: опросы (POLL: 2..12 вариантов, один/несколько ответов, анонимный/открытый) и списки задач (CHECKLIST: 1..12 пунктов). '
         'create — сообщение через MessageService.sendMessage (текст = вопрос, clientNonce — идемпотентность), не в SECRET (400); '
         'vote — замена моих голосов (пусто — отозвать; один ответ — ≤1; закрыт — 409); toggle — пункт списка (в канале — авторы); '
         'close — только автор; voters — только открытые. Изменения — message.updated. forMessages — сводка батчем на страницу (кэш запроса).',
         1860.0, 980.0, 'service')
add_node('arch_repo_postcommentread', 'arch_repo_poll', 'PollRepository',
         'Порт + JPA (#327): polls, poll_options, poll_votes — по коллекциям для батча (варианты, голоса по варианту, число проголосовавших, мои голоса).',
         2260.0, 1120.0, 'repository')
for i, s_, t, l in (('arch_e_ctrlpoll_svcpoll', 'arch_ctrl_message', 'arch_svc_poll', 'опросы (#327)'),
                    ('arch_e_svcpoll_svcmsg', 'arch_svc_poll', 'arch_svc_message', 'сообщение опроса'),
                    ('arch_e_svcpoll_repopoll', 'arch_svc_poll', 'arch_repo_poll', 'порт PollRepository'),
                    ('arch_e_repopoll_db', 'arch_repo_poll', 'arch_db', 'JPA (PostgreSQL)')):
    add_edge(edges, i, s_, t, l)
bump('arch_ctrl_message', '#327: PollController — POST /api/chats/{chatId}/polls, PUT …/messages/{id}/poll/votes, POST …/poll/options/{optionId}/toggle, '
     'POST …/poll/close, GET …/poll/voters; MessageResponse.poll (PollResponse: kind, question, multiple, anonymous, closed, voters, options[votes, chosen, doneBy]).')
bump('arch_client', '#327: опросы и списки — PollView в пузыре (до голоса варианты, после — проценты с полосками; список — галочки), '
     'CreatePollScreen (Dest.CreatePoll, «Опрос» в листе вложений, не в SECRET), «Отозвать голос»/«Завершить опрос» в меню, превью «📊 вопрос»; веб — Poll.jsx.')

s = d['db_schema_diagram']
col = lambda n, ty, nl=False, ref='', pk=False: {'name': n, 'type': ty, 'primary_key': pk, 'nullable': nl, 'references': ref}
base = next(x for x in s['nodes'] if x['id'] == 'table_chat_participants')
for tid, label, x, notes, cols in (
    ('table_polls', 'polls', 2500.0, '#327: опрос/список, привязан к сообщению (message_id unique).',
     [col('id', 'uuid', pk=True), col('message_id', 'uuid', ref='messages.id'), col('kind', 'varchar(16)'), col('question', 'varchar(300)'),
      col('multiple', 'boolean'), col('anonymous', 'boolean'), col('closed', 'boolean'), col('created_at', 'timestamptz')]),
    ('table_poll_options', 'poll_options', 2800.0, '#327: варианты/пункты; done_by/done_at — отметка пункта списка.',
     [col('id', 'uuid', pk=True), col('poll_id', 'uuid', ref='polls.id'), col('position', 'int'), col('text', 'varchar(100)'),
      col('done_by', 'uuid', True, 'users.id'), col('done_at', 'timestamptz', True)]),
    ('table_poll_votes', 'poll_votes', 3100.0, '#327: голоса; уникально (option_id, user_id).',
     [col('id', 'uuid', pk=True), col('poll_id', 'uuid', ref='polls.id'), col('option_id', 'uuid', ref='poll_options.id'),
      col('user_id', 'uuid', ref='users.id'), col('created_at', 'timestamptz')]),
):
    if not any(n['id'] == tid for n in s['nodes']):
        t = copy.deepcopy(base); t.update(id=tid, label=label, x=x, y=40.0, entity_ref='', template_version=1, notes=notes, db_columns=cols)
        s['nodes'].append(t)
add_edge(s['edges'], 'db_fk_poll_msg', 'table_polls', 'table_messages', 'message_id -> messages.id', 'foreign_key')
add_edge(s['edges'], 'db_fk_pollopt_poll', 'table_poll_options', 'table_polls', 'poll_id -> polls.id', 'foreign_key')
add_edge(s['edges'], 'db_fk_pollvote_opt', 'table_poll_votes', 'table_poll_options', 'option_id -> poll_options.id', 'foreign_key')
add_edge(s['edges'], 'db_fk_pollvote_user', 'table_poll_votes', 'table_users', 'user_id -> users.id', 'foreign_key')

d['changelog'].append({'id': 'changelog_327_polls', 'at': '2026-12-23 22:00:00', 'kind': 'feature',
                       'text': 'Опросы (один или несколько ответов, анонимные или открытые, проценты) и списки задач в чатах (#327).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', node('arch_client')['template_version'], 'spec', m['intent']['project_info']['spec_version'])
