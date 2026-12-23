"""#313 (часть 8, P1 #9 + P2): упоминания, вложения, поиск, папки — без запросов в цикле."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
notes = {
    'arch_svc_message': ' #313: syncMentions — все @-токены одним запросом (UserRepository.findByUsernamesIgnoreCase, lower(username) in …), а не запрос на токен.',
    'arch_svc_attachment': ' #313: claimForMessage — сообщение и чат (признак SECRET) читаются один раз, а не на каждое вложение.',
    'arch_svc_user': ' #313: searchByNickname — присутствие пачкой (onlineAmong); listChatFolders — счётчики чатов одним group by (countChatsByFolder).',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_313_small_n_plus_one', 'at': '2026-12-24 07:30:00', 'kind': 'perf',
                       'text': 'Меньше запросов к базе при упоминаниях, вложениях, поиске людей и открытии папок (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
