"""#100 (follow-up): лента чата не обнуляется при повторных загрузках во время пролистывания.

Android 1.13.0. Клиентский фикс: повторный loadInitial (SSE-событие, опрос вне CONNECTED,
возврат в чат) заменял ленту первой страницей с сервера и выбрасывал уже пролистанные
старые страницы; fetchNewer возвращал false при отсутствии новых сообщений, и обработчики
трактовали это как «надо перезагрузить» — лента сбрасывалась каждые 20 с опроса. Теперь:
mergeTimeline вливает свежую страницу в ленту (обновление по id, старые страницы целы),
fetchNewer возвращает true, когда лента актуальна, а reachedStart не сбрасывается обратно.
«Очистить историю» (#7) сначала сбрасывает ленту (resetForReload), чтобы merge не оставил
старые сообщения. Бэкенд не менялся.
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

n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
add = ('Лента не обнуляется при повторных загрузках (#100-fix): loadInitial вливает свежую первую страницу '
       'в уже пролистанную ленту (mergeTimeline: обновление известных по id, старые страницы целы, '
       'reachedStart не сбрасывается), fetchNewer возвращает true когда новых нет — раньше false означал '
       '«перезагрузить» и опрос каждые 20 с сбрасывал пролистанное. «Очистить историю» (#7) зовёт '
       'resetForReload перед loadInitial, иначе merge оставил бы старые сообщения.')
n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + add).strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_100_cache_scroll_keep', 'at': '2026-12-18 15:20:00', 'kind': 'fix',
    'text': 'Android 1.13.0 (#100, follow-up): при пролистывании чата лента больше не обнуляется и не '
            'подгружается заново — повторный loadInitial (SSE-событие/опрос) вливает свежую страницу через '
            'mergeTimeline, не трогая загруженные вверх старые страницы; fetchNewer при отсутствии новых '
            'сообщений больше не вызывает перезагрузку (опрос каждые 20 с больше не сбрасывал позицию). '
            '«Очистить историю» сначала сбрасывает ленту (resetForReload). Бэкенд не менялся.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
