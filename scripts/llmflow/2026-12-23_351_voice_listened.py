"""#351: прослушивание голосовых и кружков — синхронно и видно отправителю; превью «(0:07)»."""
import copy, json, sys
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
ctrl = next((x['id'] for x in nodes if x['id'] in ('arch_ctrl_attachment', 'arch_ctrl_attachments')), 'arch_ctrl_message')
bump(ctrl, '#351: POST /api/attachments/{id}/listened — отметить прослушивание голосового/кружка (участник; своё — без изменений; '
     'другие виды — 400); AttachmentResponse.listenedByMe/listened (прослушано мной / кем-то кроме отправителя), батчем на страницу '
     '(VoiceListenService, voice_listens); отметка — message.updated.')
n = bump('arch_client', '#351: точка «не прослушано» у голосовых и кружков — у получателя до прослушивания, у отправителя — пока его не '
         'прослушали (синхронно через сервер, VoicePlayedStore.markListened); отступы в голосовом; превью «Голосовое сообщение (0:07)», '
         'в уведомлении — 🎙 и время в скобках.')
s = d['db_schema_diagram']
if not any(x['id'] == 'table_voice_listens' for x in s['nodes']):
    t = copy.deepcopy(next(x for x in s['nodes'] if x['id'] == 'table_chat_participants'))
    col = lambda nm, ty, ref='', pk=False: {'name': nm, 'type': ty, 'primary_key': pk, 'nullable': False, 'references': ref}
    t.update(id='table_voice_listens', label='voice_listens', x=3400.0, y=40.0, entity_ref='', template_version=1,
             notes='#351: кто прослушал голосовое/кружок (PK attachment_id + user_id).',
             db_columns=[col('attachment_id', 'uuid', 'attachments.id', True), col('user_id', 'uuid', 'users.id', True), col('listened_at', 'timestamptz')])
    s['nodes'].append(t)
d['changelog'].append({'id': 'changelog_351_voice_listened', 'at': '2026-12-23 23:40:00', 'kind': 'feature',
                       'text': 'Прослушивание голосовых и кружков синхронизируется и видно отправителю; превью «Голосовое сообщение (0:07)» (#351).'})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
