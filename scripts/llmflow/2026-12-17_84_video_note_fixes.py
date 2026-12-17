"""#14: кружок — качество SD, сброс состояния до загрузки, защита от наложения записей."""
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

note('arch_client', 'Android (#14): запись кружка ограничена качеством SD (12 с ≈ 2,5 МБ вместо 28 МБ и отказа сервера по лимиту 10 МБ); состояние записи сбрасывается сразу после Finalize, до загрузки, поэтому ошибка отправки не держит оверлей и таймер; нельзя начать новую запись поверх активной; жест гарантированно завершается (finally, потерянный жест считается отменой).')

d['changelog'].append({'id': 'changelog_84_video_note_fixes', 'at': '2026-12-17 07:30:00', 'kind': 'fix',
    'text': 'Android 1.11.8 (#14): запись кружка больше не весит десятки мегабайт — CameraX Recorder ограничен Quality.SD с фолбэком (12 с: 28 МБ → ~2,5 МБ; раньше сервер отклонял по лимиту 10 МБ). Состояние записи сбрасывается сразу после Finalize, до загрузки: ошибка отправки не оставляет оверлей и таймер висеть. Добавлены защита от старта новой записи поверх активной и гарантированное завершение жеста (finally; потерянный жест = отмена). Проверено adb на устройстве: 12-секундный кружок записан и отправлен в «Избранное».'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
