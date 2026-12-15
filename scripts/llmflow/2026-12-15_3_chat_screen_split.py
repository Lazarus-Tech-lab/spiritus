"""#3: ChatScreen разрезан на файлы и держатели состояния — отражение в llmflow (структура клиента, без смены API)."""
import json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
n = [x for x in d['diagrams'][0]['nodes'] if x['id'] == 'arch_client'][0]
n['notes'] = n['notes'].rstrip() + (' Экран чата (Android, #3) разбит: ChatScreens.kt — только сборка экрана; ChatTimeline.kt — '
    'держатель ленты (история, пагинация, SSE/опрос, E2EE-сессия); ChatRecorders.kt — состояние записи голосовых и кружков; '
    'ChatRecordingUi.kt — оверлей кружка, панели голосового, кнопка записи; ChatDialogs.kt — меню/правка/удаление/прочтения; '
    'ChatBubbles.kt — пузыри; ChatAttachments.kt — скачивание, сохранение, превью вложений; ChatRecordingTrim.kt — обрезка; '
    'CommentsScreen/SearchInChatScreen/ForwardPickerScreen — отдельные файлы.')
n['template_version'] = int(n['template_version']) + 1
d['changelog'].append({'id': 'changelog_3_chat_screen_split', 'at': '2026-12-15 21:00:00', 'kind': 'refactor',
    'text': 'Android #3: ChatScreen разрезан на файлы и держатели состояния (ChatTimelineState, VoiceRecorderState, VideoNoteRecorderState) без изменения поведения.'})
save(LF, d)
m = load(MF)
m['intent']['elements']['arch_client']['expected_version'] = n['template_version']
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
