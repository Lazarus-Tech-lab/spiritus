"""#11: UnifiedPush — пуш-.ping через дистрибьютора без вечного SSE-демона. Бэкенд 1.12.0, Android 1.12.0."""
import copy, json, sys
sys.stdout.reconfigure(encoding='utf-8')
root = sys.argv[1]
LF, MF = root + '/spiritus.llmflow', root + '/sync.manifest.json'
load = lambda p: json.loads(open(p, 'rb').read().decode('utf-8'))
def save(p, d):
    open(p, 'wb').write((json.dumps(d, ensure_ascii=False, indent=2) + '\n').replace('\n', '\r\n').encode('utf-8'))
d = load(LF)
m = load(MF)
el = m['intent']['elements']
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

note('arch_ctrl_user', 'GET/POST /api/users/me/push-registrations и DELETE /{id} (#11): UnifiedPush — endpoint' 'ы дистрибьюторов пользователя (максимум 10, идемпотентно по (user, endpoint)).')
note('arch_svc_user', 'PushService (#11): валидация endpoint (http/https, хост, ≤500 символов), лимит 10 регистраций на пользователя, идемпотентный upsert; таблица push_registrations (миграция V11).')
note('arch_worker_notification', 'PushDispatcher + HttpPushSender (#11): после SSE-публикации notification.created — .ping {chatId,messageId} POST-ом на каждый endpoint дистрибьютора получателя (таймауты, ошибки не влияют на SSE); mute чата подавляет только пуш.')
note('arch_client', 'Android (#11): пакет push/ — константы протокола UnifiedPush (UnifiedPush.kt), приёмник UpReceiver (REGISTER_RESULT → сохранить endpoint и зарегистрировать на сервере; MESSAGE → лог, уведомление рисует дистрибьютор); секция «Пуш-уведомления» в настройках уведомлений; syncPush при входе/старте, снятие регистрации при logout; демон SSE остаётся страховкой. Без Firebase/Google.')

# DTO запроса/ответа — по образцу dto_reaction_user_response
tpl = next(x for x in d['saved_services'] if x['id'] == 'dto_sticker_response')
def make_dto(nid, name, x, y, desc, notes_, fields):
    dto = copy.deepcopy(tpl)
    dto.update({'id': nid, 'name': name, 'x': x, 'y': y, 'version': 1})
    dto['description'] = desc
    dto['props']['label'] = name
    dto['props']['notes'] = notes_
    dto['props']['dto_fields'] = fields
    for io in dto.get('inputs', []) + dto.get('outputs', []):
        if io.get('dto_ref') == tpl['id']:
            io['dto_ref'] = nid
    d['saved_services'].append(dto)
    return {'element_id': nid, 'kind': 'component:dto', 'expected_version': 1, 'expected_files': []}

created = {
    'dto_push_registration_request': make_dto(
        'dto_push_registration_request', 'PushRegistrationRequest', 1000.0, 880.0,
        'Регистрация endpoint UnifiedPush (#11)',
        'Тело POST /api/users/me/push-registrations (#11): endpoint (http/https URL, до 500 символов, обязателен), distributor (package дистрибьютора, до 128, необязателен).',
        ['endpoint', 'distributor']),
    'dto_push_registration_response': make_dto(
        'dto_push_registration_response', 'PushRegistrationResponse', 1000.0, 960.0,
        'Endpoint UnifiedPush в ответе (#11)',
        'Ответ GET/POST /api/users/me/push-registrations (#11): id регистрации, endpoint, distributor, createdAt.',
        ['id', 'endpoint', 'distributor', 'createdAt']),
}

d['changelog'].append({'id': 'changelog_11_push_unified', 'at': '2026-12-17 03:30:00', 'kind': 'feature',
    'text': '#11 (ROADMAP этап 4): UnifiedPush — пуш-уведомления без вечного SSE-демона. Бэкенд 1.12.0: push_registrations (V11, ≤10 на пользователя), GET/POST/DELETE /api/users/me/push-registrations; spiritus-notification шлёт .ping {chatId,messageId} всем endpoint\'ам получателя (mute подавляет только пуш). Android 1.12.0 (versionCode 20): пакет push/ (константы протокола, UpReceiver), секция «Пуш-уведомления» в настройках, syncPush при входе/старте, снятие при logout; уведомление рисует дистрибьютор, демон SSE — страховка. Без Firebase/Google.'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
for k, c in created.items():
    el[k] = c
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, list(created), 'spec', m['intent']['project_info']['spec_version'])