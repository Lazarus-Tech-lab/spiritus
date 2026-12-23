"""#408: капсула реакции — эмодзи и аватарки поставивших внутри пузыря; userIds в сводке; анонимность события в каналах."""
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
    'arch_svc_reaction': ' #408: ReactionSummary.userIds — кто поставил (≤ 3, свежие первыми), только если на сообщении всего ≤ AVATAR_LIMIT (3) поставивших и не пост канала (сообщения и чаты — пачкой); событие message.reactions на пост канала — actorId автора поста, не поставившего (не раскрывать анонимные реакции).',
    'arch_client': ' #408: ReactionPill — капсулы реакций внутри пузыря под текстом (у стикеров/кружков — под ними): эмодзи и аватарки поставивших (userIds → участники чата) или число; в постах канала — всегда число.',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_408_reaction_pill', 'at': '2026-12-24 14:00:00', 'kind': 'feature',
                       'text': 'Реакции — капсулами внутри сообщения: эмодзи и аватарка поставившего (если их немного), иначе число.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
