"""#156: Лимит длины сообщения (#156): сервер отклоняет текст длиннее 4096 символов (24576 для шифротекста SECRET); клиент делит """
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

note('arch_svc_message', "#156: лимит длины текста сообщения — MessageService.MAX_BODY_LENGTH=4096 символов (MAX_SECRET_BODY_LENGTH=24576 для base64-шифротекста SECRET), проверка при отправке и правке, при превышении 400 err_validation 'body is too long'.")
note('arch_client', '#156: Android делит длинный текст на части по MAX_MESSAGE_LENGTH=4096 (core/MessageSplit.kt, splitMessage) при отправке из ChatScreen.sendText, каждая часть шифруется отдельно в SECRET; вложения идут с первой частью; в композере счётчик символов при >90% лимита (strings_message_limit.xml).')

d['changelog'].append({
    'id': 'changelog_156_message_limit',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Лимит длины сообщения (#156): сервер отклоняет текст длиннее 4096 символов (24576 для шифротекста SECRET); клиент делит длинный текст на части (core/MessageSplit.kt: по абзацу/строке/пробелу, без разрыва суррогатных пар), вложения уходят с первой частью, в композере счётчик при приближении к лимиту.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
