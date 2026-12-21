"""#150: Первое подключение к серверу с самоподписанным сертификатом требует подтверждения отпечатка SHA-256 — раньше он закрепля"""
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

note('arch_client', '#150: TOFU с подтверждением — при первом подключении к серверу с недоверенным системой сертификатом отпечаток не закрепляется молча: CertMonitor.decide() → NEEDS_CONFIRMATION, хендшейк обрывается UnconfirmedCertificateException, сертификат публикуется в pendingConfirmation; AppRoot показывает «Доверять этому серверу?» (хост, SHA-256 для сверки вне канала, субъект, срок), «Доверять» → confirmPending (пин сохраняется, повтор проходит), «Отмена» → ничего не закрепляется. Несовпадение пина по-прежнему обрывает соединение; существующие пины не затрагиваются.')

d['changelog'].append({
    'id': 'changelog_150_cert_confirm',
    'at': '2026-12-21 13:00:00',
    'kind': 'security',
    'text': 'Первое подключение к серверу с самоподписанным сертификатом требует подтверждения отпечатка SHA-256 — раньше он закреплялся молча (#150).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
