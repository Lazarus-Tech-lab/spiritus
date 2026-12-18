"""#84: кружок раскрывается при запуске с перемоткой; превью записи — ровный круг (TextureView)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client')
n['notes'] = ((n.get('notes') or '').rstrip() +
    ' Кружок в ленте (#14/#84): при запуске пользователем раскрывается (190 → 280 dp, анимация), '
    'внутри круга появляется слайдер перемотки (MediaPlayer.seekTo, позиция/длительность), после окончания '
    'сворачивается обратно; автоплей без звука остаётся маленьким. Превью после записи — TextureView '
    'с MediaPlayer и круглой обрезкой (outline setOval + applyVideoTransform centerCrop): VideoView/SurfaceView '
    'не резался Compose-клипом и круг превращался в овал.').strip()
n['template_version'] = int(n['template_version']) + 1
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_84_video_note_expand_preview', 'at': '2026-12-17 09:30:00', 'kind': 'feature',
    'text': 'Android 1.11.8 (#84/#14): кружок при запуске раскрывается (190 → 280 dp) и получает перемотку — слайдер внутри круга (seekTo, время позиция/длительность), после завершения сворачивается; автоплей без звука остаётся компактным. Починен баг «кружок превращается в овал» на экране предпросмотра после записи: VideoView (SurfaceView) заменён на TextureView + MediaPlayer с круглой обрезкой (outline setOval) и centerCrop-трансформом applyVideoTransform.'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
