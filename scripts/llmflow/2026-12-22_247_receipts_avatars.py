"""#247: аватарки в «Просмотрах» не обновлялись и строки не открывали профиль.

Android: personRow передавал версию аватарки null — дисковый кэш отдавал первую загруженную
картинку. Теперь «Просмотры» и список реакций берут URL и updatedAt из актуальных участников
чата (ParticipantResponse.updatedAt — версия кэша, #48); тап по строке «Просмотров» открывает
профиль. Бэкенд и API не менялись.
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
    ' #247: «Просмотры» и «Реакции» (ChatDialogs) — аватарка и её версия (updatedAt) из актуальных '
    'участников чата, а не из ответа readReceipts (кэш больше не держит старую картинку); тап по '
    'строке «Просмотров» открывает профиль.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_247_receipts_avatars',
    'at': '2026-12-22 23:30:00',
    'kind': 'fix',
    'text': 'В «Просмотрах» и списке реакций аватарки обновляются вместе с профилем (#247), по строке '
            '«Просмотров» можно перейти в профиль.'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
