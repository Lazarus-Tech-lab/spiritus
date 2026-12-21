"""#204: Бэкенд, N+1 (#204): превью ответов и профили участников загружаются пачкой (цели ответов, вложения, имена — по одному за"""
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

note('arch_svc_message', '#204: MessageService.findReplyTargets — цели ответов страницы одним запросом (MessageRepository.findAllById), те же правила, что findReplyTarget (тот же чат, не истекло). ApiMapper строит превью ответов пачкой (replyPreviews: цели, их вложения и имена авторов — по запросу на всё), в ленте и в списке чатов.')
note('arch_svc_user', '#204: UserService.getProfileViews — профили пачкой: findAllById + PresencePort.onlineAmong (Redis MGET в RedisPresenceAdapter, по умолчанию — по одному); ApiMapper использует его для участников всех чатов списка.')
note('arch_cache', '#204: presence пачкой — MGET по ключам presence:{userId} (RedisPresenceAdapter.onlineAmong) вместо hasKey на каждого участника.')
note('arch_db', '#204: миграция V20261221_1__perf_indexes — idx_messages_parent (частичный, parent_message_id IS NOT NULL) и idx_stickers_pack; spring.flyway.out-of-order=true (датированные миграции по docs/TEAM.md).')

d['changelog'].append({
    'id': 'changelog_204_backend_n_plus_1',
    'at': '2026-12-21 13:00:00',
    'kind': 'perf',
    'text': 'Бэкенд, N+1 (#204): превью ответов и профили участников загружаются пачкой (цели ответов, вложения, имена — по одному запросу на страницу; профили участников — один запрос в БД и один MGET в Redis на весь список чатов); индексы messages(parent_message_id) и stickers(pack_id); Flyway out-of-order для датированных миграций.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
