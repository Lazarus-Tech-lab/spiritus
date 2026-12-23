"""#395: Иконка приложения на выбор — стандартная или минималистичная; тематическая иконка Android 13+ совпадает с выбранной."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#395: два варианта иконки (стандартная / минималистичная) — activity-alias .LauncherStandard (по умолчанию) и .LauncherMinimal → MainActivity, у MainActivity своего LAUNCHER нет; выбор — «Оформление» → «Иконка приложения» (core/AppIcon: PackageManager.setComponentEnabledSetting, DONT_KILL_APP). У каждого варианта свой фон, передний план и монохром (Monet) из той же картинки; значок уведомлений ic_stat_note — всегда минималистичный. Генератор scripts/gen_app_icon.py выпускает оба варианта."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_395_app_icon_variants', 'at': '2026-12-24 10:30:00', 'kind': 'feature',
                       'text': "Иконка приложения на выбор — стандартная или минималистичная; тематическая иконка Android 13+ совпадает с выбранной."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
