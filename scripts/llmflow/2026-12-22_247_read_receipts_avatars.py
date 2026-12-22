"""#247: аватарки в «Кто прочитал» обновляются после смены профиля; строки меню кликабельны.

Бэкенд 1.24.0: GET …/read-receipts — ReaderInfoResponse дополнен updatedAt (версия профиля
users.updated_at), клиент сбрасывает по ней кэш аватарки. Android 1.23.1: ReceiptRow кликабелен
(тап — профиль пользователя), AvatarCircle получает version=updatedAt.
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

RECEIPTS_DESC = ('Кто прочитал сообщение (по lastReadAt участников; виден отправителю). '
                 'ReaderInfoResponse: userId, username, displayName, avatarUrl, lastReadAt, updatedAt (#247)')

# Контроллер: описание эндпоинта read-receipts + notes.
ctrl = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_ctrl_message')
for ep in ctrl.get('endpoints', []):
    if ep.get('path', '').endswith('/read-receipts'):
        ep['description'] = RECEIPTS_DESC
note('arch_ctrl_message', '#247: ReaderInfoResponse read-receipts дополнен updatedAt (users.updated_at) — '
     'клиент сбрасывает по ней кэш аватарки читателя (раньше аватарка «замерзала» на первой загруженной).')

# Копия контроллера в components_diagram — то же описание, версия узла.
for n in d['components_diagram']['nodes']:
    if n['id'] == 'comp_message_exchange_copy_arch_ctrl_message':
        for ep in n.get('endpoints', []):
            if ep.get('path', '').endswith('/read-receipts'):
                ep['description'] = RECEIPTS_DESC
        n['template_version'] = int(n.get('template_version', 0)) + 1

# Клиент.
note('arch_client', '#247: «Кто прочитал» — строки кликабельны (тап открывает профиль пользователя, диалог '
     'закрывается первым), аватарка грузится с version=updatedAt (сброс кэша при смене аватарки профиля). Android 1.23.1.')

# Композит обмена сообщениями.
c = next(x for x in d['saved_services'] if x['id'] == 'comp_message_exchange')
c['effects'] = c.get('effects', []) + ['Read-receipts: ReaderInfoResponse.updatedAt — версия профиля для сброса кэша аватарки на клиенте (#247)']
c['version'] = int(c['version']) + 1
bumped['comp_message_exchange'] = c['version']

d['changelog'].append({
    'id': 'changelog_247_read_receipts_avatars',
    'at': '2026-12-22 12:00:00',
    'kind': 'fix',
    'text': '#247: аватарки в «Кто прочитал» обновляются после смены профиля (ReaderInfoResponse.updatedAt → сброс кэша аватарки), '
            'строки меню кликабельны — тап открывает профиль. Бэкенд 1.24.0, Android 1.23.1.'
})
save(LF, d)
for k, v in bumped.items():
    if k in el:
        el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
