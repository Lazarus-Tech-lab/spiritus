"""#390: Запись голосового: панель записи — на месте поля ввода, а не под ним; свайп вверх для замка срабатывает надёжнее."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#390: панель записи голосового (VoicePanel) лежит в строке ввода поверх поля (FrameLayout inputCell), а не отдельной строкой под ней — высота поля ввода при удержании не меняется, кнопка не уезжает из-под пальца, поле не теряет фокус; панель непрозрачная (solidField). Замок записи (RecordButton): порог 64 dp (было 100), «липкий» — сработав, не сбрасывается, если палец съехал; ACTION_CANCEL после замка запись не отменяет."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_390_voice_record_panel', 'at': '2026-12-24 09:00:00', 'kind': 'fix',
                       'text': "Запись голосового: панель записи — на месте поля ввода, а не под ним; свайп вверх для замка срабатывает надёжнее."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
