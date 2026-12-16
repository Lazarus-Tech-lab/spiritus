"""#70: возврат из подраздела настроек на экран настроек (состояние вкладок и стек Dest в MainNavState)."""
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

nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
n = nodes['arch_client']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #70: состояние вкладок и стек Dest вынесены в ui/MainNav.kt (MainNavState + BackResult, юнит-тест MainNavTest); выбранная вкладка и стек живут над MainTabsScreen, поэтому возврат из подраздела настроек (pop) остаётся на вкладке «Настройки» (3), а «Назад» на корне сбрасывает вкладку на 0 и только повторный уходит в фон (AT_ROOT); закрытие/смена сервера и логаут — clearToMain().').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_70_settings_back', 'at': '2026-12-16 15:30:00', 'kind': 'fix',
    'text': 'Android (#70): возврат из подраздела настроек на экран настроек, а не на список чатов — вкладка и стек Dest вынесены в ui/MainNav.kt (MainNavState: push/pop/replaceRoot/selectTab/clearToMain/handleBack с BackResult), MainTabsScreen получает tab/onTabChange, глобальный BackHandler в AppRoot сбрасывает вкладку на корне и сворачивает приложение только на AT_ROOT; юнит-тест MainNavTest.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
