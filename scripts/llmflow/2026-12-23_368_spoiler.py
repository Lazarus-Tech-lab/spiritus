"""#368: Спойлеры: не видны при отправке и в цитате ответа, мерцают, открываются плавно и остаются открытыми (#368)."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#368: спойлер — строка отправки рисует разметку (не сырые ||…||), превью (лента, цитата ответа, уведомление, закреп, комментарии) через TextStyles.preview («░»), скрытый текст мерцает (SpoilerSpan), открывается плавно, открытые спойлеры помнятся по id сообщения (SpoilerReveals)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_368_spoiler', 'at': '2026-12-24 02:50:00', 'kind': 'fix',
                       'text': "Спойлеры: не видны при отправке и в цитате ответа, мерцают, открываются плавно и остаются открытыми (#368)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
