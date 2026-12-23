"""#265: полноэкранный просмотр видео.

Android: тап по обычному видео в ленте (чат, комментарии) открывает ui/chat/VideoPlayerOverlay —
TextureView + MediaPlayer со звуком, пауза/продолжение, перемотка SeekBar, время, панели прячутся
по тапу и через 2,5 с, закрытие крестиком, «Назад» и свайпом вниз. Кружки (VIDEO_MESSAGE) играют
в ленте как раньше. BubbleEnv.onOpenVideo.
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
    ' #265: обычное видео по тапу — на весь экран (ui/chat/VideoPlayerOverlay: MediaPlayer на TextureView, '
    'пауза, перемотка, время, автоскрытие панелей, закрытие свайпом вниз); BubbleEnv.onOpenVideo задают '
    'ChatScreen и CommentsScreen; кружки — в ленте, как раньше.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_265_fullscreen_video',
    'at': '2026-12-23 00:30:00',
    'kind': 'feat',
    'text': 'Видео открывается на весь экран (#265): пауза, перемотка, время, закрытие свайпом вниз. Кружки играют в ленте.'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
