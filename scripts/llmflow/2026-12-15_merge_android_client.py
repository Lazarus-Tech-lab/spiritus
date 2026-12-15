"""Мёрж master (клиент друга: кэш вложений, меню вложений, кружки) в feature/review-stage-0-1 — отражение в llmflow."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
n = [x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client'][0]
n['notes'] = n['notes'].rstrip() + (' Кэш вложений на диске (filesDir: картинки, стикеры WebM + кадры, кружки, файлы) с сохранёнными '
    'пропорциями; меню ⋮ у вложений (скачать в галерею/загрузки, открыть снаружи); кружки без пузыря, камера '
    'привязывается только при видимом оверлее, запись стартует после готовности VideoCapture, отправка — после Finalize; '
    'пузырь ≤80% ширины; пошаговая системная «Назад», в корне — сворачивание в фон.')
n['template_version'] = int(n['template_version']) + 1
d['changelog'].append({'id': 'changelog_merge_android_client_cache', 'at': '2026-12-15 20:00:00', 'kind': 'feature',
    'text': 'Android (PR #2, отражено при мёрже): дисковый кэш вложений, меню вложений, переработка записи и показа кружков, drawer, back-навигация. Совмещено с 1.3.0: запрос камеры через rememberPermissionRequest, MediaViewer + меню вложений.'})
save(LF, d)
m = load(MF)
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
