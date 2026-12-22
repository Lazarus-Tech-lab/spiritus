"""#249: смена языка открывала чат вместо настроек.

Android: MainActivity при пересоздании (смена языка → recreate, тема) перечитывала старый
intent с open_chat_id (приложение открыто из уведомления), и App заменял стек этим чатом.
Теперь intent разбирается только при первом создании (savedInstanceState == null) и не при
запуске из «Недавних»; open_chat_id после разбора удаляется из intent.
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
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' #249: MainActivity разбирает intent (open_chat_id, «Поделиться») только при первом создании '
    '(savedInstanceState == null) и не при запуске из «Недавних»; open_chat_id после разбора удаляется — '
    'пересоздание при смене языка/темы восстанавливает стек и не открывает чат из старого уведомления.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_249_recreate_intent',
    'at': '2026-12-22 22:30:00',
    'kind': 'fix',
    'text': 'Смена языка больше не перебрасывает в чат (#249): при пересоздании экрана приложение не '
            'перечитывает старый запуск из уведомления, остаётся на «Настройках».'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
