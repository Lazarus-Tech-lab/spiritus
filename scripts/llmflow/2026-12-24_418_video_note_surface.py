"""#418: Исправлено падение при отправке кружка (оставшийся случай после 1.37.0)."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#418: VideoNoteOverlay — из onSurfaceTextureDestroyed предпросмотр останавливается без удаления вида (stopPreview(removeView = false)): удаление TextureView внутри его же колбэка — вложенный releaseSurfaceTexture, который освобождал и обнулял поверхность, и внешний вызов падал NPE на SurfaceTexture.release() (после #399 — вместо StackOverflowError)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_418_video_note_surface', 'at': '2026-12-24 14:30:00', 'kind': 'fix',
                       'text': "Исправлено падение при отправке кружка (оставшийся случай после 1.37.0)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
