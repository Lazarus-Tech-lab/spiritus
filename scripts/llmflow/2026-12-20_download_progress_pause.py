"""Прогресс скачивания файла на сообщении: пауза и отмена (пауза продолжается по Range).

Бэкенд: GET /api/attachments/{id}/content принимает одиночный Range (start-end, start-,
-suffix) → 206 + Content-Range + Accept-Ranges; Range вне файла → 416 + bytes */total;
невалидный/мульти-Range игнорируется (200). Версия backend 1.17.0 → 1.18.0.

Android: ApiClient.downloadAttachmentTo получил onProgress (раз в 256 КБ), appendFrom
(Range → 206 дописывает частичный файл) и кооперативную отмену (ensureActive на каждом
чанке). FileDownloads (на уровне процесса) управляет загрузками: state на пузыре файла —
LinearProgressIndicator с кнопками пауза/продолжить/отмена, частичный .part переживает
паузу и рестарт приложения. Скачивание в меню ⋮ и по клику на файл идёт через трекер.
"""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_ctrl_attachment',
     'GET content: поддержка одиночного Range (bytes=start-end | start- | -suffix) для '
     'паузы/дозагрузки на клиенте — 206 + Content-Range + Accept-Ranges: bytes; вне файла → '
     '416 + Content-Range: bytes */total; невалидный/мульти-Range игнорируется (200).')

note('arch_client',
     'Скачивание с прогрессом на сообщении: downloadAttachmentTo(onProgress раз в 256 КБ, '
     'appendFrom → Range/206 — продолжение частичного файла, ensureActive на чанке для '
     'отмены); FileDownloads (на уровне процесса) — state Map<attachmentId, DownloadState> '
     'для LinearProgressIndicator на пузыре файла с паузой/продолжить/отмена; .part '
     'переживает паузу и рестарт приложения; меню ⋮ (скачать/открыть) идёт через трекер.')

d['changelog'].append({
    'id': 'changelog_download_progress_pause',
    'at': '2026-12-20 09:55:00',
    'kind': 'feat',
    'text': 'backend 1.18.0 + Android: прогресс скачивания файла прямо на сообщении с '
            'паузой и отменой. Бэкенд: GET attachments/{id}/content принимает Range → 206 '
            '(Content-Range/Accept-Ranges), вне файла → 416, кривой Range → 200. Android: '
            'downloadAttachmentTo с прогрессом и продолжением частичного файла по Range, '
            'FileDownloads — трекер загрузок уровня процесса, на пузыре документа '
            'LinearProgressIndicator + пауза/продолжить/отмена; меню ⋮ через трекер. '
            'Проверка: mvn verify (AttachmentControllerRangeTest + Range в '
            'V4FlowIntegrationTest), testDebugUnitTest + assembleDebug.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
