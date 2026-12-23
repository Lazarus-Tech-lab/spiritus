"""#324: повторное удержание выбранного сообщения сразу выделяет текст, «Цитировать» — фрагмент.

Android: MessageView.longPress(rawX, rawY) — при MessageActions.wantsTextSelection выделение слова под
пальцем (синтетическое нажатие + performLongClick), пункт «Цитировать» в системном меню выделения →
onQuoteFragment (ответ + цитата фрагмента в поле ввода, как #160).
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
n['notes'] = (n.get('notes') or '').rstrip() + (' #324: повторное удержание единственного выбранного сообщения сразу '
              'выделяет слово под пальцем (ручки, системное меню); в меню выделения «Цитировать» — ответ + цитата фрагмента в поле ввода.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_324_quote_selection', 'at': '2026-12-23 14:00:00', 'kind': 'feature',
                       'text': 'Повторное удержание выбранного сообщения выделяет текст, выделенный фрагмент можно процитировать (#324).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
