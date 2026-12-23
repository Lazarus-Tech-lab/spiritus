"""#338: иконка приложения из макета (призрак) — лаунчер, тематическая иконка, значок уведомлений, favicon веба."""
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
n['notes'] = (n.get('notes') or '').rstrip() + (' #338: иконка — призрак из макета (design/icon, scripts/gen_app_icon.py): '
              'адаптивная (фон #4D84D8, передний план — вектор), тематическая Android 13+ и значок уведомлений ic_stat_note — силуэт PNG; '
              'веб — favicon.svg.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_338_app_icon', 'at': '2026-12-23 20:00:00', 'kind': 'feature',
                       'text': 'Новая иконка приложения и значок уведомлений — призрак из макета; иконка вкладки в вебе (#338).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
