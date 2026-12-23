"""#330: голосовые — скорость запоминается, мини-плеер (доигрывает вне чата), свайп вкладок медиа в профиле."""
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
n['notes'] = (n.get('notes') or '').rstrip() + (' #330: VoicePlayer — скорость в настройках (init при старте), что играет (chatId, title); '
              'голосовое доигрывает вне чата (SECRET — останавливается с экраном); VoicePlayerBar — мини-плеер под шапкой чата и над '
              'нижней панелью (пауза, имя, время, скорость, закрыть, тап — чат); вкладки «Медиа/Файлы/Ссылки» листаются свайпом.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({'id': 'changelog_330_voice_player', 'at': '2026-12-23 21:00:00', 'kind': 'feature',
                       'text': 'Голосовые: скорость запоминается, мини-плеер — голосовое доигрывает вне чата; вкладки медиа в профиле листаются свайпом (#330).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
