"""#127, follow-up: тост «Обновлений нет» при ручной проверке обновлений.

AppUpdater: check() разложен на checkDetailed() → CheckResult (Update / UpToDate /
Failed) — раньше сбой сети и «обновлений нет» были неотличимы (оба — null).
AppUpdateState.requestManualCheck() по итогу показывает тост: обновление — диалог,
«нет» — update_none, ошибка сети — update_check_failed. Строки в обоих strings.xml.
Без подъёма версии Android: фикс поедет в релиз 1.20.0 вместе с #24 (PR #146).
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
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_client',
     '#127 follow-up: ручная проверка обновлений из настроек сообщает результат тостом. '
     'AppUpdater.checkDetailed() возвращает CheckResult (Update / UpToDate / Failed) — '
     'раньше «обновлений нет» и «сеть недоступна» оба давали null; check() остался '
     'обёрткой для авто-проверки. AppUpdateState.requestManualCheck(): обновление — диалог, '
     'иначе тост update_none («Обновлений нет») или update_check_failed. Строки в обоих '
     'strings.xml; версия Android не поднималась — фикс поедет в релиз 1.20.0 с #24.')

d['changelog'].append({
    'id': 'changelog_127_no_updates_toast',
    'at': '2026-12-21 13:00:00',
    'kind': 'fix',
    'text': 'Ручная проверка обновлений (#127, follow-up): если обновлений нет, показывается '
            'тост «Обновлений нет» — раньше нажатие «Проверить обновления» молчало и было '
            'непонятно, сработало ли. AppUpdater: check() разложен на checkDetailed() с '
            'CheckResult (Update / UpToDate / Failed), чтобы при недоступной сети показывать '
            '«Не удалось проверить обновления», а не «Обновлений нет»; строки в обоих '
            'strings.xml. Версия Android не поднималась — фикс поедет в релиз 1.20.0 с #24.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
