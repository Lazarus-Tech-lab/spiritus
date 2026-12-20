"""#127: ручная проверка обновлений на клиенте.

Android: в настройках добавлен пункт «Проверить обновления» (SettingsRow,
строки settings_check_updates в обоих локалях). Он запускает ручную проверку:
AppUpdater.check с respectPostpone = false — игнорирует «Позже» и интервал.
Найденное обновление показывается тем же диалогом (скачать/установить).
Состояние диалога обновления вынесено в AppUpdateState; AppUpdateDialog
принимает state. Версия Android поднята 1.17.0 → 1.18.0 (versionCode 32 → 33).

Формат файлов сохраняется (LF в этом рабочем дереве; json.dumps indent=2).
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
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client',
     '#127: в настройках Android добавлен пункт «Проверить обновления» (SettingsRow, '
     'строки settings_check_updates в обоих локалях) — ручная проверка обновлений: '
     'AppUpdater.check с respectPostpone = false, игнорирует «Позже» и интервал; '
     'найденное обновление показывается тем же диалогом (скачать/установить). '
     'Состояние диалога обновления вынесено в AppUpdateState; AppUpdateDialog принимает state. '
     'Версия Android поднята 1.17.0 → 1.18.0 (versionCode 32 → 33).')

d['changelog'].append({
    'id': 'changelog_127_manual_update_check',
    'at': '2026-12-20 12:00:00',
    'kind': 'feat',
    'text': 'Ручная проверка обновлений на клиенте (#127): в настройках Android добавлен '
            'пункт «Проверить обновления» (строки settings_check_updates в обоих локалях) — '
            'он запускает AppUpdater.check с respectPostpone = false (игнорирует «Позже» '
            'и интервал) и показывает найденное обновление в стандартном диалоге '
            '(скачать/установить). Состояние диалога обновления вынесено в AppUpdateState; '
            'AppUpdateDialog принимает state; версия Android поднята 1.17.0 → 1.18.0 '
            '(versionCode 32 → 33).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
