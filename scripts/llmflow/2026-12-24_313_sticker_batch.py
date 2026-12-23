"""#313 (часть 9, P1 #8): каталог и «мои паки» — счётчики и установленные пачкой."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_svc_stickerpack')
n['notes'] = (n.get('notes') or '').rstrip() + (' #313: searchPacks/listMine — счётчики стикеров одним group by (countStickersByPackIds), '
    'установленные — одним findUserPacks, паки «моих» — одним findPacksByIds (раньше 2–3 запроса на пак). Пагинация каталога — отдельно (меняет контракт).')
n['template_version'] = int(n.get('template_version') or 1) + 1
if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_313_sticker_batch', 'at': '2026-12-24 08:00:00', 'kind': 'perf',
                       'text': 'Панель стикеров открывается с меньшим числом запросов к базе (#313).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_svc_stickerpack', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
