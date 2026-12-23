"""#329: Музыка в чатах: отправка аудиофайлов кнопкой «Музыка», карточка трека с перемоткой, воспроизведение вне чата в мини-плеере (#329)."""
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
n['notes'] = (n.get('notes') or '').rstrip() + ' ' + "#329: музыка — MusicView для вложений AUDIO (название/исполнитель из имени файла, длительность, размер, прогресс и перемотка), играет общий VoicePlayer (доигрывает вне чата, мини-плеер с названием трека, фокус MUSIC), кнопка «Музыка» в листе вложений (audio/*)."
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_329_music', 'at': '2026-12-24 00:30:00', 'kind': 'feature',
                       'text': "Музыка в чатах: отправка аудиофайлов кнопкой «Музыка», карточка трека с перемоткой, воспроизведение вне чата в мини-плеере (#329)."})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
