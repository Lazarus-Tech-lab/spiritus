"""#295: меню сообщения — анимация, лёгкое увеличение, закрытие тапом.

Android: MessageMenu — затемнение проявляется плавно, снимок сообщения на своём месте чуть
увеличивается (1.04, поверх чата — лента не сдвигается), реакции и карточка действий вырастают
со стороны сообщения; исчезновение — в обратную сторону. Тап по свободному месту или по самому
сообщению закрывает меню (корневой контейнер раньше забирал тап).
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
    ' #295: меню сообщения (MessageMenu) — плавное появление/исчезновение, снимок сообщения на месте чуть '
    'увеличивается поверх чата, реакции и действия вырастают со стороны сообщения; тап по свободному месту '
    'или по сообщению закрывает меню.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_295_message_menu_anim',
    'at': '2026-12-23 04:00:00',
    'kind': 'feat',
    'text': 'Меню сообщения появляется и исчезает плавно, само сообщение чуть увеличивается поверх чата, тап мимо '
            'меню его закрывает (#295).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
