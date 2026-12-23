"""#319: свои смайлики — паки вида EMOJI, токен <:😀:packId:stickerId> в тексте, Android и веб."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').encode('utf-8'))
d = load(LF); m = load(MF)
el = m['intent']['elements']
nodes = d['diagrams'][0]['nodes']
def bump(i, note):
    n = next(x for x in nodes if x['id'] == i)
    n['notes'] = (n.get('notes') or '').rstrip() + ' ' + note
    n['template_version'] = int(n['template_version']) + 1
    el[i]['expected_version'] = n['template_version']
    return n
svc = next((x['id'] for x in nodes if x['id'] in ('arch_svc_stickerpack', 'arch_svc_sticker', 'arch_svc_stickers')), None)
if svc: bump(svc, '#319: вид пака kind — STICKER (по умолчанию) | EMOJI (свои смайлики); createPack(..., kind), неизвестный — 400; '
          'StickerPackResponse.kind. Смайлики — обычные стикеры пака EMOJI (та же загрузка/отдача).')
n = bump('arch_client', '#319: свои смайлики — токен <:😀:packId:stickerId> в тексте; CustomEmojiSpan (картинка размером с шрифт, '
         'анимированные анимируются, до загрузки — эмодзи) в сообщениях и поле ввода (частично стёртый токен удаляется целиком); '
         'вкладка «Мои» в панели смайлов; подсказки своих смайликов при эмодзи вместе с текстом (замена эмодзи перед курсором); '
         'превью/уведомления/цитаты — запасной эмодзи; «Набор эмодзи» при создании пака. Веб — CustomEmoji.jsx.')
d['changelog'].append({'id': 'changelog_319_custom_emoji', 'at': '2026-12-24 01:30:00', 'kind': 'feature',
                       'text': 'Свои смайлики: наборы эмодзи, смайлики в тексте размером с эмодзи (в том числе анимированные), подсказки при вводе (#319).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'], 'svc', svc)
