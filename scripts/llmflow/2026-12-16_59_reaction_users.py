"""#59: кто поставил реакцию — GET …/messages/{id}/reactions, DTO ReactionUserResponse."""
import copy, json, sys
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

# Сервис: метод reactedUsers
svc = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_svc_reaction')
svc['methods'].append({'id': 'meth_reaction_users', 'name': 'reactedUsers', 'kind': 'text', 'steps': [], 'links': [],
    'description': 'Кто поставил реакцию (#59): проверка доступа как у чтения сообщений (участник, в канале — подписчик; чужое сообщение — 404), реакции сообщения, имена пачкой через UserRepository.findAllById (без N+1), свежие сверху; удалённых пользователей пропускает.'})
svc['notes'] = (svc.get('notes') or '').rstrip() + ' Плюс reactedUsers (#59): GET …/messages/{id}/reactions — [{userId, displayName, username, avatarUrl, emoji, createdAt}], свежие сверху.'
svc['template_version'] = int(svc['template_version']) + 1
bumped['arch_svc_reaction'] = svc['template_version']

# Контроллер и клиент
note('arch_ctrl_message', 'GET /api/chats/{chatId}/messages/{messageId}/reactions (#59) — кто поставил реакцию: List<ReactionUserResponse>, свежие сверху.')
note('arch_client', 'Android (#59): долгое нажатие на чип реакции и строка «Реакции: N» в меню сообщения открывают ReactionUsersSheet — вкладки «Все (N)» и по эмодзи, тап по строке — профиль пользователя.')

# Новый DTO в saved_services — по образцу dto_sticker_response
tpl = next(x for x in d['saved_services'] if x['id'] == 'dto_sticker_response')
dto = copy.deepcopy(tpl)
dto.update({'id': 'dto_reaction_user_response', 'name': 'ReactionUserResponse', 'x': 1000.0, 'y': 880.0, 'version': 1})
dto['description'] = 'Кто поставил реакцию (#59)'
dto['props']['label'] = 'ReactionUserResponse'
dto['props']['notes'] = 'Ответ GET /api/chats/{chatId}/messages/{messageId}/reactions (#59): userId, displayName, username, avatarUrl (/api/public/avatars/{userId} или null), emoji, createdAt; свежие сверху. Удалённых пользователей сервер пропускает.'
dto['props']['dto_fields'] = ['userId', 'displayName', 'username', 'avatarUrl', 'emoji', 'createdAt']
d['saved_services'].append(dto)
created = {'dto_reaction_user_response': ('component:dto', 1)}

d['changelog'].append({'id': 'changelog_59_reaction_users', 'at': '2026-12-16 15:00:00', 'kind': 'feature',
    'text': '#59: GET …/messages/{id}/reactions — кто поставил реакцию (ReactionUserResponse: пользователь + эмодзи, свежие сверху; имена пачкой без N+1); Android — ReactionUsersSheet (долгое нажатие на чип, строка «Реакции: N» в меню, тап — профиль).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
for k, (kind, v) in created.items():
    el[k] = {'element_id': k, 'kind': kind, 'expected_version': v, 'expected_files': []}
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, list(created), 'spec', m['intent']['project_info']['spec_version'])