"""#173: Анимированные аватарки (#173): бэкенд принимает GIF; клиент грузит GIF без кадрирования, в профиле аватарка анимируется """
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

note('arch_svc_user', '#173: аватарка принимает GIF (UserService.AVATAR_TYPES, contentTypeOf .gif; анимированный WebP принимался и раньше) — файл хранится как есть, анимация не теряется; ChatService использует тот же список.')
note('arch_client', '#173: загрузка GIF-аватарки без кадрирования (ProfileScreen, uploadAvatarFromUri) и анимированная крупная аватарка в профиле — ui/AnimatedAvatar.kt (isAnimatedImage по сигнатуре GIF/WebP-ANIM, AnimatedAvatarOverlay поверх AvatarCircle через AnimatedSticker); в списках и шапках остаётся статичный кадр.')

d['changelog'].append({
    'id': 'changelog_173_animated_avatars',
    'at': '2026-12-21 13:00:00',
    'kind': 'feat',
    'text': 'Анимированные аватарки (#173): бэкенд принимает GIF; клиент грузит GIF без кадрирования, в профиле аватарка анимируется (AnimatedAvatarOverlay), в списках остаётся статичный кадр.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
