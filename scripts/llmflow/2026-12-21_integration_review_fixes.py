"""#review: Исправления по ревью интеграции: дебаунс записи позиции ленты, удалён мёртвый код смены камеры, кэш проверки анимированн"""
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

note('arch_client', 'Ревью интеграции 2026-12-21: позиция ленты (#152) пишется в SharedPreferences не на каждый кадр прокрутки, а после остановки (collectLatest + 400 мс); из записи кружка удалена мёртвая ветка «switch» (отрезки при смене камеры) после перехода на persistent-запись (#176); регэксп «;» в CodeHighlight вынесен в поле; индекс эмодзи стикеров живёт 10 мин (сбрасывается правками паков); анимированная аватарка помечает статичный файл, чтобы не скачивать его при каждом открытии профиля.')

d['changelog'].append({
    'id': 'changelog_review_integration_review_fixes',
    'at': '2026-12-21 13:00:00',
    'kind': 'refactor',
    'text': 'Исправления по ревью интеграции: дебаунс записи позиции ленты, удалён мёртвый код смены камеры, кэш проверки анимированной аватарки, мелкие оптимизации.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
