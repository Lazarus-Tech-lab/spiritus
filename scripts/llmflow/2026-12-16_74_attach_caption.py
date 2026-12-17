"""#74: перенос текста поля ввода в подпись вложения и очистка инпута только после успешной отправки (только Android)."""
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

nodes = {n['id']: n for n in d['diagrams'][0]['nodes']}
n = nodes['arch_client']
n['notes'] = ((n.get('notes') or '').rstrip() + ' #74: при открытии предпросмотра вложения (скрепка → галерея/камера/системный пикер/файл, вставка медиа из буфера) набранный текст поля ввода переносится в подпись AttachPreviewDialog как есть (ui/AttachCaptionLogic.kt, openPreviewFromInput); отмена и ошибка отправки поле ввода не очищают, очистка — только после успешной отправки; «Поделиться» сохраняет свою подпись.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_74_attach_caption', 'at': '2026-12-16 15:10:00', 'kind': 'bugfix',
    'text': 'Android (#74): текст из поля ввода переносится в подпись вложения при выборе медиа скрепкой (галерея, камера, системный пикер, файл) и вставке из буфера; отмена/ошибка отправки не очищают инпут, успешная отправка очищает его (чистые функции AttachCaptionLogic + AttachCaptionTest).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
