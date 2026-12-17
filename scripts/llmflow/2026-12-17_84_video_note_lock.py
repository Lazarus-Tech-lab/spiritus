"""#84: починка «замка» кружка — переход holding → locked больше не пересоздаёт камеру."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = ((n.get('notes') or '').rstrip() +
    ' Кружок (#84): камера биндится только на входе/выходе из сессии записи (cameraNeeded = holding|locked), '
    'а не на каждую смену state — иначе переход holding → locked пересоздавал VideoCapture и unbindAll обрывал запись.').strip()
n['template_version'] = int(n['template_version']) + 1
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_84_video_note_lock', 'at': '2026-12-17 09:00:00', 'kind': 'bugfix',
    'text': 'Android 1.11.8 (#84): починен «замок» записи кружка. LaunchedEffect биндил камеру по ключу video.state, поэтому переход holding → locked пересоздавал Recorder/VideoCapture, unbindAll завершал активную запись с ошибкой и оверлей закрывался. Теперь камера биндится по булеву cameraNeeded (holding|locked); после «Стоп» → предпросмотр → «Отправить» кружок уходит в чат, кэш-файл удаляется. Админ-лимит загрузки (10 МБ) проверяется по полному размеру файла на старте и complete — кружок пишется в SD (~2,5 МБ за 12 с), чтобы укладываться в лимит.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
