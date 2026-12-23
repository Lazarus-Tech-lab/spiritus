"""#350: Выбор микрофона для голосовых: телефона или подключённой гарнитуры (#350)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#350: микрофон для голосовых (Настройки → Чаты): авто / телефон / гарнитура (проводная, USB, Bluetooth) — core/MicSource: setPreferredDevice, Bluetooth — канал связи (setCommunicationDevice на 12+, SCO раньше), освобождается после записи. Пауза записи — в режиме «замок» (была)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_350_voice_mic_source', 'at': '2026-12-24 00:00:00', 'kind': 'feature',
                       'text': "Выбор микрофона для голосовых: телефона или подключённой гарнитуры (#350)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
