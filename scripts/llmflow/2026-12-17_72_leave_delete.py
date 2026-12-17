"""#72: выход из группы/канала и удаление чата владельцем."""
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

note('arch_ctrl_chat', 'POST /{chatId}/leave и DELETE /{chatId} (#72).')
note('arch_svc_chat', 'leaveChat/deleteChat (#72): выход участника из группы/канала; владелец удаляет чат с сообщениями, файлами, уведомлениями и участниками (единственный OWNER не может просто выйти).')
note('arch_repo_chat', 'deleteChat (#72).')
note('arch_client', 'Android (#72): в меню шапки группы/канала «Покинуть» для участника и «Удалить чат» для владельца (с подтверждением), после действия возврат из чата.')

d['changelog'].append({'id': 'changelog_72_leave_delete', 'at': '2026-12-17 02:00:00', 'kind': 'feature',
    'text': 'Backend 1.12.0 + Android 1.11.7 (#72): POST /api/chats/{id}/leave (выход из группы/канала; единственный OWNER должен передать владение или удалить чат) и DELETE /api/chats/{id} (удаление только OWNER: сообщения, вложения с файлами, уведомления, участники, pinned-сообщение). Android: пункты в меню шапки «Покинуть группу/канал» и «Удалить чат» с подтверждением, после успеха возврат из чата.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
