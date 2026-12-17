"""#58: секретный чат расшифровывает сообщения — свой hello не заучивается как ключ собеседника."""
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

# Android-клиент: починка расшифровки в секретном чате
note('arch_client', 'Android 1.11.1 (#58): секретный чат снова расшифровывает сообщения — свой hello больше не заучивается как ключ собеседника (SecretSession.learnFromMessage отбрасывает собственный публичный ключ), испорченное сохранённое значение игнорируется и перезаписывается настоящим hello; хранилище ключей вынесено в интерфейс SecretKeyStore (реализация — SessionStore), логика покрыта тестом SecretSessionTest.')

d['changelog'].append({'id': 'changelog_58_secret_decrypt', 'at': '2026-12-16 18:00:00', 'kind': 'fix',
    'text': 'Android 1.11.1 (#58): в SECRET-чате текст сообщений не расшифровывался — собственный hello попадал в learnFromMessages и сохранялся как ключ собеседника, после чего сессия считалась по DH(свой priv, свой pub) и не расшифровывала чужие сообщения. Теперь свой ключ отбрасывается, заведомо испорченное сохранённое значение игнорируется, а настоящий hello собеседника перезаписывает его; SessionStore реализует SecretKeyStore, тест SecretSessionTest. Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
