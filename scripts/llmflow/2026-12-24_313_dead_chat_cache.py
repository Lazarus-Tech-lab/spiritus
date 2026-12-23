"""#313 (часть 7, P1 #6): удалена мёртвая инвалидация chat-list:{userId} в Redis (ключ нигде не записывался)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
dg = d['diagrams'][0]
dg['edges'] = [e for e in dg.get('edges', []) if e.get('id') != 'arch_e_svcchat_cache']
el.pop('arch_e_svcchat_cache', None)
notes = {
    'arch_cache': ' #313: кэша списка чатов нет — мёртвая инвалидация chat-list:{userId} (ChatCachePort/RedisChatCacheAdapter) удалена: ключ нигде не записывался, а DEL на каждого участника шёл на каждое сообщение внутри транзакции.',
    'arch_svc_chat': ' #313: ChatCachePort убран (инвалидация несуществующего кэша).',
    'arch_svc_message': ' #313: при отправке/пересылке больше нет SELECT участников и DEL в Redis ради несуществующего кэша списка чатов.',
}
for n in dg['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_313_dead_chat_cache', 'at': '2026-12-24 07:00:00', 'kind': 'perf',
                       'text': 'Отправка сообщения стала легче: убрана бесполезная очистка несуществующего кэша в Redis (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
