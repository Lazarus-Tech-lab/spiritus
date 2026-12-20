"""Лимит загрузки 4 ГБ: default maxUploadSizeMb 4096, диапазон админ-настроек 1–4096,
чанковая отправка больших файлов на Android с прогрессом.

Бэкенд: SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB 10 → 4096 (строки в БД нет —
дефолт применяется сразу); AdminSettingsService/UpdateAdminSettingsRequest —
диапазон 1–4096; аватарка (UserService) и стикер (StickerPackService) больше
не растут вместе с лимитом файлов: MIN(лимит платформы, 10 МБ), у аватарки чата
потолок и так был фиксированным (MAX_AVATAR_BYTES).

Android: uploadOne маршрутизирует по размеру — файлы >4 МБ и видеосообщения
грузятся чанками по 512 КБ (uploadFileChunked получил onProgress → uploadProgress
пузыря), мелкие — одним запросом; content:// нашего FileProvider копируется
в outbox перед загрузкой, чтобы не читать большой файл в память.

Версии: backend 1.16.0 → 1.17.0, Android 1.15.0 → 1.16.0 (versionCode 31) —
с учётом уже смерженного #13 (там был 1.16.0 / 1.15.0).
"""
import json, sys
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

note('arch_client',
     'Лимит 4 ГБ: uploadOne грузит файлы >4 МБ (и видеосообщения) чанками по 512 КБ через '
     'uploadFileChunked с onProgress (прогресс пузыря uploadProgress), мелкие — одним запросом; '
     'content:// нашего FileProvider стабилизируется в outbox перед загрузкой (не читаем большой '
     'файл в память).')

note('arch_svc_settings',
     'Диапазон maxUploadSizeMb расширен до 1–4096 МБ (было 1–100) — под лимит файлов 4 ГБ.')

note('arch_ctrl_admin',
     'UpdateAdminSettingsRequest: @Max(4096) (было 100).')

note('arch_svc_user',
     'setAvatar: лимит = MIN(лимит платформы, 10 МБ) — аватарка не растёт вместе '
     'с лимитом файлов (сообщение об ошибке называет фактический потолок).')

note('arch_svc_stickerpack',
     'Стикер: лимит = MIN(лимит платформы, 10 МБ) (MAX_STICKER_BYTES) — не растёт '
     'вместе с лимитом файлов.')

note('arch_repo_settings',
     'DEFAULT_MAX_UPLOAD_SIZE_MB = 4096 (4 ГБ); seed-строки в БД нет — дефолт действует, '
     'пока админ не сохранит настройку.')

d['changelog'].append({
    'id': 'changelog_upload_limit_4gb',
    'at': '2026-12-20 07:30:00',
    'kind': 'feat',
    'text': 'backend 1.17.0 + Android 1.16.0: лимит одного файла 4 ГБ. Бэкенд: '
            'SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB 10 → 4096, админ-настройка 1–4096 МБ '
            '(было 1–100); аватарка и стикер ограничены MIN(лимит платформы, 10 МБ). '
            'Android: uploadOne грузит файлы >4 МБ и видеосообщения чанками по 512 КБ '
            '(uploadFileChunked + onProgress → прогресс пузыря), мелкие — одним запросом, '
            'content:// FileProvider копируется в outbox. Прогресс чанковой загрузки раньше '
            'не показывался вовсе. Проверка: mvn verify, testDebugUnitTest + assembleDebug.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
