"""#159: Markdown как в Telegram (#159): экранирование, --подчёркнутый--, очистка форматирования; подсветка кода с автодетектом я"""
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

note('arch_client', '#159/#160/#161 поверх #148: TextStyles — экранирование обратной косой чертой, подчёркнутый --текст-- (<u> остаётся для совместимости), метка языка кода в StyleSpan.lang; TextFormatOps.clear + пункт «Очистить форматирование»; core/CodeHighlight.kt — подсветка блоков кода (автодетект по сигнатурам Java/C++/C#/Python/Bash/Kotlin/JS/SQL/JSON/Markdown, метка автора приоритетнее, без детекта — без подсветки); core/QuoteCollapse.kt — длинные цитаты (>5 строк) сворачиваются, тап раскрывает.')

d['changelog'].append({
    'id': 'changelog_159_markdown_telegram',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Markdown как в Telegram (#159): экранирование, --подчёркнутый--, очистка форматирования; подсветка кода с автодетектом языка (#161); сворачивание длинных цитат (#160).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
