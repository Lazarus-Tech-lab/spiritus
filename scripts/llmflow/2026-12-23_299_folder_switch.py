"""#299: при переключении папки мелькала прошлая папка (или новая не показывалась).

Android: ChatListPane.FolderSwipeFrame.switchTo — въезд новой папки запускается после того, как
ListAdapter применил её список (submitList сравнивает в фоне); раньше въезжала старая папка и
подменялась на лету. Запасной запуск через 300 мс, если список не изменился.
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
n['notes'] = (n.get('notes') or '').rstrip() + ' #299: смена папки — въезд после применения списка адаптером (ChatListPane.afterCommit), без мелькания прошлой папки.'
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_299_folder_switch', 'at': '2026-12-23 06:30:00', 'kind': 'fix',
                       'text': 'При переключении папок больше не мелькает прошлая папка (#299).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
