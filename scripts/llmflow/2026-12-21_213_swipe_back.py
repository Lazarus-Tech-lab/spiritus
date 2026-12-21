"""#213: Свайп вправо из чата в ленту чатов с анимацией: чат уезжает за пальцем, под ним видна лента (#213)."""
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

note('arch_client', '#213: свайп вправо из чата — назад (ui/SwipeBack.kt, SwipeBackHost в AppRoot вокруг рендера текущего экрана): экран едет за пальцем, под ним рисуется предыдущий (только во время жеста) с гаснущим затемнением; жест перехватывается в Initial-проходе, только если движение явно вправо и горизонтальное (свайп влево — ответ — и вертикальная прокрутка не затрагиваются); отпускание дальше трети ширины или быстрый жест — pop(), иначе возврат (shouldCompleteSwipeBack).')

d['changelog'].append({
    'id': 'changelog_213_swipe_back',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Свайп вправо из чата в ленту чатов с анимацией: чат уезжает за пальцем, под ним видна лента (#213).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
