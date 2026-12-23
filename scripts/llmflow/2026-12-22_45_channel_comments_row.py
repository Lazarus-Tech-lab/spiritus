"""#45 (A16): «Комментарии канала» под каналом в ленте чатов, линия иерархии — в ленте, не в канале.

Android: withCommentThreads ставит строку «Комментарии канала» сразу под её каналом (а не по
времени), для каждого канала владельца/админа, даже без комментариев; ChatRow.Tree (PARENT/CHILD)
рисует линию от аватарки канала вниз к строке комментариев (отступ, аватарка 40 dp); у поста в
канале угловая линия к «Комментариям» убрана (кнопка осталась). Экран — ChannelCommentsScreen.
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
    ' #45: строка «Комментарии канала» стоит в ленте сразу под своим каналом (withCommentThreads), у каждого '
    'канала владельца/админа, даже без комментариев; ChatRow.Tree PARENT/CHILD рисует линию иерархии от аватарки '
    'канала к строке комментариев; в самом канале угловая линия у поста убрана. Тап — ChannelCommentsScreen.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_45_channel_comments_row',
    'at': '2026-12-23 01:00:00',
    'kind': 'feat',
    'text': 'В ленте чатов под каналом (для владельца и админов) — соединённая с ним линией строка «Комментарии '
            'канала» со всеми комментариями канала; в самом канале линия у постов убрана (#45).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
