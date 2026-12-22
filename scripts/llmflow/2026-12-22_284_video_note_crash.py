"""#284: воспроизведение кружков роняло приложение.

Android: MediaPlayer.onError в VideoView открывал файл внешним приложением, а FileProvider не знал
папку кэша вложений (files/attachments_cache) → IllegalArgumentException на главном потоке.
Исправлено: путь attachments_cache в file_paths.xml; openFile не роняет процесс; ошибка плеера —
в журнал (AppLog «video»), тост, плеер освобождается. Плеер (аппаратный декодер) создаётся только по
тапу — раньше готовился для каждого видимого видео/кружка, на Samsung декодеров не хватало.
"""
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
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = (n.get('notes') or '').rstrip() + (
    ' #284: VideoView — MediaPlayer создаётся только по тапу (до тапа постер), ошибка плеера — AppLog + тост, '
    'без открытия внешним приложением; FileProvider знает files/attachments_cache, openFile не роняет процесс.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_284_video_note_crash',
    'at': '2026-12-23 01:30:00',
    'kind': 'fix',
    'text': 'Исправлено падение при воспроизведении кружков и видео (#284); видеоплеер создаётся только по тапу.'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
