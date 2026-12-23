"""#274: в группах и каналах владелец и администраторы удаляют чужие сообщения (в т.ч. комментарии)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']
def bump(i, note):
    n = next(x for x in nodes if x['id'] == i)
    n['notes'] = (n.get('notes') or '').rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1
    el[i]['expected_version'] = n['template_version']
    return n
bump('arch_svc_message', '#274: deleteOwn — своё сообщение всегда; чужое — OWNER/ADMIN группы или канала (requireCanDelete), '
     'в личных чатах и у участников — 403; правка — только своих.')
n = bump('arch_client', '#274: «Удалить» у чужих сообщений и комментариев — владельцу и администраторам группы/канала '
         '(canDeleteMessage: меню, удаление выделенных, комментарии).')
d['changelog'].append({'id': 'changelog_274_admin_delete', 'at': '2026-12-23 20:30:00', 'kind': 'feature',
                       'text': 'Владелец и администраторы группы или канала могут удалять чужие сообщения и комментарии (#274).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
