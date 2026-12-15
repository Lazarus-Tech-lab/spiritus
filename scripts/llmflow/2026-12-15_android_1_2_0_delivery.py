"""Android 1.2.0: самообновление + публикация из основной ветки — отражение в spiritus.llmflow."""
import json, sys
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
bumped = {}
c = nodes['arch_client']
c['notes'] += (' Android самообновляется из GitHub Releases (AppUpdater): раз в 6 ч ищет APK '
               'spiritus-<versionName>-<versionCode>.apk новее установленного и ставит его системным установщиком '
               '(подпись должна совпадать).')
c['template_version'] += 1; bumped['arch_client'] = c['template_version']
g = nodes['arch_nginx']
g['notes'] = (g.get('notes') or '').rstrip() + (' Прод: docker-compose.prod.yml берёт образы ghcr.io/<owner>/spiritus-* '
              '(публикует CI из основной ветки), scripts/server-update.sh по systemd-таймеру делает git pull + compose pull + up -d.')
g['template_version'] += 1; bumped['arch_nginx'] = g['template_version']
d['changelog'].append({
    'id': 'changelog_android_1_2_0_delivery',
    'at': '2026-12-15 14:00:00',
    'kind': 'delivery_pipeline',
    'text': ('Доставка обновлений: CI собирает и тестирует каждую ветку; из основной ветки публикует Docker-образы в GHCR '
             'и подписанный APK в GitHub Release; сервер обновляется скриптом по таймеру (или по SSH из CI), '
             'Android 1.2.0 сам предлагает обновление. Бэкенд-код не менялся (версия 1.1.0); arch_client v3, arch_nginx v2.')
})
save(LF, d)
m = load(MF)
for k, v in bumped.items():
    m['intent']['elements'][k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, m['intent']['project_info']['spec_version'])
