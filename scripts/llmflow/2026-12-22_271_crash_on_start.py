"""#271: Android 1.25.0 падал сразу при запуске у вошедших пользователей.

Причина: HomeScreen.NavItem — правило themed{} срабатывает сразу при создании и вызывало
render(), который обращался к полю view до его присваивания (NPE в главном экране). Исправлено
(корень держится отдельно). Добавлен StartupTest (Robolectric): запуск — свежая установка,
вошедший пользователь на телефоне и планшете — и открытие/закрытие каждого Dest; подменный
AndroidKeyStore для тестов. Android 1.25.0 → 1.25.1 (versionCode 45 → 46).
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
    ' 1.25.1 (#271): падение при запуске — HomeScreen.NavItem в themed{} (срабатывает сразу) обращался '
    'к ещё не присвоенному view; исправлено. StartupTest (Robolectric, подменный AndroidKeyStore, ручная '
    'инициализация WorkManager): запуск без входа, вошедший пользователь на телефоне и планшете, '
    'открытие/закрытие каждого Dest — падения View при создании теперь ловятся тестами.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_271_crash_on_start',
    'at': '2026-12-22 23:00:00',
    'kind': 'fix',
    'text': 'Android 1.25.1: исправлено падение сразу при запуске у вошедших пользователей (#271, '
            'нижняя панель главного экрана). Добавлен тест запуска приложения и открытия всех экранов.'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
