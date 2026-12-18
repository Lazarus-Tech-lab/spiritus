"""#77: расширенный набор реакций и сортировка недавних в быстром ряду."""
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

n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
add = ('Реакции (#77): QUICK_REACTIONS расширен до 14 эмодзи, ряд прокручивается горизонтально; '
       'недавние реакции сортируются первыми (sortedQuickReactions), recents хранятся в DataStore (ключ reaction_recents, '
       'pushReactionRecent вызывается только при установке реакции, снятие не запоминает); «👍» остаётся первой для двойного тапа.')
n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + add).strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_77_reactions_expanded', 'at': '2026-12-18 02:30:00', 'kind': 'feature',
    'text': '#77: быстрый ряд реакций расширен до 14 эмодзи и прокручивается горизонтально; недавние реакции (DataStore, reaction_recents) показываются первыми (sortedQuickReactions), запись — только при установке реакции, не при снятии; двойной тап по-прежнему ставит 👍.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])