"""#262: в превью ленты чатов не показывать «Сообщение удалено».

Бэкенд: последнее сообщение чата (findLastByChatId / findLastByChatIds) — последнее
неудалённое (deleted_at IS NULL): удалив последнее, видим предыдущее; удалены все — превью
пустое. Клиенты не менялись: Android перечитывает ленту по событию message.deleted.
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

note('arch_repo_message', '#262: findLastByChatId/findLastByChatIds возвращают последнее неудалённое '
                          'сообщение (deleted_at IS NULL) — удалённые в превью ленты чатов не попадают; '
                          'удалены все — пусто.')
note('arch_svc_chat', '#262: lastMessage в listMyChats/getChatView — последнее неудалённое сообщение.')

d['changelog'].append({
    'id': 'changelog_262_deleted_last_message',
    'at': '2026-12-22 22:00:00',
    'kind': 'fix',
    'text': 'Лента чатов больше не показывает «Сообщение удалено» в превью (#262): последним считается '
            'последнее неудалённое сообщение, а если удалены все — превью пустое. Тест в '
            'SpiritusFlowIntegrationTest.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
