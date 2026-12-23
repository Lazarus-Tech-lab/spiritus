"""#404: каналы — реакции на пост анонимны (кто поставил — только OWNER/ADMIN), просмотры поста — readCount."""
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
    'arch_svc_reaction': ' #404: reactedUsers на пост канала (parentMessageId null) — только OWNER/ADMIN, остальным 403: реакции на посты анонимны.',
    'arch_client': ' #404: в посте канала у реакций только счётчик (список поставивших — удержание чипа и «Реакции» в меню — только модераторам, canSeeReactors), просмотры — глаз и readCount у времени (compactCount: 1.2K, 15K, 1.3M).',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_404_channel_reactions_views', 'at': '2026-12-24 12:30:00', 'kind': 'feature',
                       'text': 'Каналы: у реакций на посты только счётчик (кто поставил — видят админы), у поста — счётчик просмотров.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
