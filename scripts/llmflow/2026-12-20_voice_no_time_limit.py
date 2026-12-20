"""Голосовое без лимита по времени: запись не обрывается по таймеру (потолок 180 с снят).

Android: VoiceRecorderState.runTimer больше не останавливает запись на 180 с;
durationSec голосового — coerceAtLeast(1) (был coerceIn(1, 180)). Кружок
(VIDEO_MESSAGE) остался с лимитом 180 с: MAX_RECORD_SEC переименован в
MAX_VIDEO_NOTE_SEC, прогресс кружка и автостоп работают как раньше.

Бэкенд (1.18.0): durationSec ≥ 1 обязателен для VOICE/VIDEO_MESSAGE, верхний лимит
180 с остался только у VIDEO_MESSAGE (Attachment, AttachmentService.upload/startUpload).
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

note('arch_client',
     'Голосовое без лимита по времени: runTimer не обрывает запись на 180 с, durationSec — '
     'coerceAtLeast(1); лимит 180 с остался только у кружка (MAX_VIDEO_NOTE_SEC, автостоп и '
     'прогресс кружка без изменений).')

note('arch_dom_attachment',
     'durationSec для VOICE/VIDEO_MESSAGE: обязателен и ≥1; верхний предел 180 с только у '
     'VIDEO_MESSAGE (голосовое без лимита по времени).')

note('arch_svc_attachment',
     'upload/startUpload: durationSec ≥ 1 обязателен для VOICE/VIDEO_MESSAGE; ≤180 с '
     'проверяется только для VIDEO_MESSAGE (голосовое без потолка).')

d['changelog'].append({
    'id': 'changelog_voice_no_time_limit',
    'at': '2026-12-20 10:20:00',
    'kind': 'fix',
    'text': 'Голосовое сообщение без лимита по времени: запись больше не обрывается на 180 с '
            '(Android runTimer + durationSec coerceAtLeast(1)); на бэкенде durationSec для '
            'VOICE без верхнего предела (≥1 обязателен), лимит 180 с остался только у кружка '
            'VIDEO_MESSAGE (MAX_VIDEO_NOTE_SEC). Проверка: mvn verify (V3FlowIntegrationTest: '
            'VOICE 181 с — 201, VIDEO_MESSAGE 181 с — 400), testDebugUnitTest + assembleDebug.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
