"""#258 (A7): черновики сообщений.

Android: core/Drafts — разметка поля ввода по (сервер, чат) в SharedPreferences «drafts»,
пустой удаляется, счётчик changes для ленты. ChatScreen подставляет черновик при открытии,
сохраняет через 400 мс после набора и при уходе с экрана, отправка очищает поле — и черновик.
Лента чатов: «Черновик: …» (красная метка) вместо превью последнего сообщения. В SECRET не
храним. Бэкенд и API не менялись.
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
    ' #258 (A7): черновики — core/Drafts (SharedPreferences «drafts», ключ сервер|чат, пустой удаляется, '
    'StateFlow-счётчик changes); ChatScreen подставляет черновик при открытии, сохраняет с задержкой 400 мс и '
    'при уходе с экрана, после отправки — пусто; лента чатов показывает «Черновик: …» (ChatListState.draftsVersion, '
    'draftPreview). SECRET-черновики не хранятся.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_258_drafts',
    'at': '2026-12-23 00:00:00',
    'kind': 'feat',
    'text': 'Черновики сообщений (#258): набранный и неотправленный текст сохраняется для каждого чата и '
            'возвращается при повторном входе, в ленте чатов — «Черновик: …». В секретных чатах черновики не хранятся.'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
