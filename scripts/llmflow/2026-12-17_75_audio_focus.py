"""#75: аудиофокус запрашивать только в момент реального воспроизведения голосового/видео."""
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
n['notes'] = ((n.get('notes') or '').rstrip() + ' #75: аудиофокус управляется только через core/MediaAudioFocus.kt (единственное место клиента с requestAudioFocus/abandonAudioFocusRequest): GAIN_TRANSIENT запрашивается лишь в момент реального воспроизведения — голосовое в ленте (VoiceBubble.startPlayback), видео/кружок (VideoBubble.togglePlay), предпрослушивание записи голосового (VoiceRecorderState.togglePreviewPlay) — и немедленно освобождается при паузе/окончании/сокрытии (onDispose, уничтожение поверхности, completion-листнер, discard/release, конец вырезки в trackPreview); при потере фокуса (входящий звонок, другое приложение) воспроизведение в мессенджере встаёт на паузу; постер-трюк VideoBubble (start+pause ради первого кадра) фокус не запрашивает; на старте приложения и при инициализации медиа-модулей фокус не запрашивается никогда.').strip()
n['template_version'] = int(n['template_version']) + 1
bumped['arch_client'] = n['template_version']

d['changelog'].append({'id': 'changelog_75_audio_focus', 'at': '2026-12-17 10:30:00', 'kind': 'fix',
    'text': 'Android (#75): голосовые/видео в ленте и предпрослушивание записи наконец управляют аудиофокусом — ранний голый MediaPlayer играл смешано со сторонней музыкой, не ставя её на паузу и не возвращая; потеря фокуса (входящий звонок) игнорировалась. Новый core/MediaAudioFocus.kt: GAIN_TRANSIENT запрашивается только перед реальным start() в VoiceBubble.startPlayback, VideoBubble.togglePlay и VoiceRecorderState.togglePreviewPlay и немедленно освобождается при паузе/окончании/сокрытии; при потере фокуса воспроизведение в мессенджере встаёт на паузу. Проверка: при старте приложения и инициализации медиа-модулей запросов AudioFocus в коде нет — гипотеза аудита о паузе стороннего плеера при запуске клиента кодом не подтверждается; постер-трюк VideoBubble фокус не запрашивает.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])