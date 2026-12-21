"""#236: Самоподписанный сертификат сервера снова принимается без вопросов; ровные кнопки поля ввода, лента не мигает после свайпа, откат автокоррекции по тапу, видеостикеры WebM (#236, #237–#240)."""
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

note('arch_client', '#236: CertMonitor — первое подключение к самоподписанному серверу закрепляет отпечаток молча (Decision.PIN_FIRST), диалог подтверждения #150 удалён; несовпадение пина — обрыв. #237 кнопки поля ввода по центру строки. #238 SwipeBackHost держит предыдущий экран в композиции (key в одном цикле, изолированный OnBackPressedDispatcher). #239 откат автокоррекции (core/AutoCorrect, ui/AutoCorrectRevert.kt). #240 «Видеостикер (WebM)» в редакторе стикера. Android 1.22.2.')
note('arch_svc_stickerpack', '#240: isSupportedImage принимает WebM (EBML 1A45DFA3 или video/webm).')
note('arch_ffmpeg', '#240: imageToWebp для WebM — декодер libvpx-vp9 (альфа), при неудаче повтор штатным; результат — анимированный WebP 512 px ≤ 6 с ≤ 15 fps.')

d['changelog'].append({
    'id': 'changelog_236_cert_tofu_silent_batch',
    'at': '2026-12-21 22:08:42',
    'kind': 'fix',
    'text': 'Самоподписанный сертификат сервера снова принимается без вопросов; ровные кнопки поля ввода, лента не мигает после свайпа, откат автокоррекции по тапу, видеостикеры WebM (#236, #237–#240).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
