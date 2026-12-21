"""#229: Внутренняя перестройка кода экранов Android, поведение не менялось (#229)."""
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
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client', '#229: разрезка без изменения поведения — MiscScreens.kt удалён: ChatInfoScreen.kt (+ AddParticipantDialog), NewChatScreens.kt (NewChat/CreateChat, UserSearchList), UserProfileScreen.kt, FoldersScreen.kt, SessionsScreen.kt, AdminScreen.kt, PickerScreens.kt (тема/язык); из MainTabsScreen.kt вынесены ChatListScreen.kt, ContactsScreen.kt, MyProfileScreen.kt, SettingsScreen.kt (+ SettingsRow, shareAppLogs). Файловые private верхнего уровня стали internal; TYPING_SHOW_MS — одна internal-константа в ChatTimeline.kt.')

d['changelog'].append({
    'id': 'changelog_229_split_screens',
    'at': '2026-12-21 13:00:00',
    'kind': 'refactor',
    'text': 'Внутренняя перестройка кода экранов Android, поведение не менялось (#229).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
