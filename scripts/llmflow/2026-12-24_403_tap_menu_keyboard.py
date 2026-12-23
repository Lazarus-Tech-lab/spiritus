"""#403: Меню сообщения при открытой клавиатуре открывается у настоящего места сообщения, после того как лента опустится."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#403: openMessageMenu (тап и удержание) при открытой клавиатуре ждёт LayoutSettle — клавиатура скрыта И высота ленты не меняется 3 проверки подряд (≤ 800 мс), затем ищет пузырь по id; #366 ждал только isVisible(ime), который гаснет в начале анимации (лента ещё растёт по #257). Ожидание нужно и когда лента ещё не вернулась к полной высоте."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_403_tap_menu_keyboard', 'at': '2026-12-24 12:00:00', 'kind': 'fix',
                       'text': "Меню сообщения при открытой клавиатуре открывается у настоящего места сообщения, после того как лента опустится."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
