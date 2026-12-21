"""#167: Видео можно обрезать перед отправкой: ✂ в окне превью, без перекодирования и потери качества (#167)."""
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

note('arch_client', '#167: обрезка видео перед отправкой — в превью вложений у видео кнопка ✂ (ui/VideoTrimDialog.kt: зацикленное превью выбранного отрезка, RangeSlider, минимум 1 с); core/VideoTrim режет без перекодирования (MediaExtractor → MediaMuxer, начало по предыдущему ключевому кадру, поворот сохраняется, MediaMetadataRetriever.release() — minSdk 26), результат в cache/shared через FileProvider заменяет медиа в списке превью.')

d['changelog'].append({
    'id': 'changelog_167_video_trim',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Видео можно обрезать перед отправкой: ✂ в окне превью, без перекодирования и потери качества (#167).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
