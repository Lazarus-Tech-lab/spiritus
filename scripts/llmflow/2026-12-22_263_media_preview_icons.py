"""#263: иконки медиа в ленте чатов вместо эмодзи.

Android: превью последнего сообщения-медиа без подписи — векторная иконка из набора приложения
(ic_mic, ic_video_note, ic_image, ic_video, ic_file, ic_sticker) цветом текста перед строкой, эмодзи
из начала строки убирается (chatPreviewIcon, stripPreviewEmoji, ChatListPane.withLeadingIcon).
В уведомлениях строки с эмодзи прежние.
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
    ' #263: в ленте чатов превью медиа без подписи — векторная иконка (голосовое, кружок, фото, видео, файл, '
    'стикер) цветом текста вместо эмодзи (chatPreviewIcon, stripPreviewEmoji, ImageSpan в ChatListPane); '
    'в уведомлениях эмодзи остаются.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_263_media_preview_icons',
    'at': '2026-12-23 00:15:00',
    'kind': 'feat',
    'text': 'В ленте чатов у голосовых, кружков, фото, видео, файлов и стикеров — аккуратные иконки приложения '
            'вместо эмодзи (#263).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
