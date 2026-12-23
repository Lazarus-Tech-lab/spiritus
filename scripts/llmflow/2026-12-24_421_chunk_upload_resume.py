"""#421: загрузка частями — повтор куска не портит файл (сервер пишет по позиции, клиент перечитывает кусок по новому смещению)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
notes = {
    'arch_svc_attachment': ' #421: appendChunk пишет кусок по позиции offset (FileChannel: truncate(offset), position, write), а не APPEND — повтор куска после потерянного сохранения receivedSize не дублирует данные; размер проверяется до записи; файл короче offset — 409 (начать загрузку заново).',
    'arch_client': ' #421: uploadFileChunked — после ошибки, если сервер сообщил другое receivedSize, кусок перечитывается с нового смещения (раньше старый кусок уходил по новому смещению — дубль, битый кружок/видео).',
}
for n in d['diagrams'][0]['nodes']:
    if n['id'] in notes:
        n['notes'] = (n.get('notes') or '').rstrip() + notes[n['id']]
        n['template_version'] = int(n.get('template_version') or 1) + 1
        if n['id'] in el: el[n['id']]['expected_version'] = n['template_version']
        print(n['id'], n['template_version'])
d['changelog'].append({'id': 'changelog_421_chunk_upload_resume', 'at': '2026-12-24 15:00:00', 'kind': 'fix',
                       'text': 'Обрыв связи или перезапуск сервера во время загрузки больше не портит кружки и видео.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('spec', m['intent']['project_info']['spec_version'])
