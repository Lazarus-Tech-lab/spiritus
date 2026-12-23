"""#254: не больше 10 закреплённых чатов на пользователя.

Бэкенд: ChatService.setChatPinned — новое закрепление при 10 уже закреплённых отклоняется
409 `err_pin_limit` (details[0] — лимит); повтор для уже закреплённого — без изменений
(порядок прежний), снять можно всегда; если закреплено больше 10 (до #254), они остаются.
Порт ChatRepository.countPinnedChats → JpaChatParticipantRepository.countByUserIdAndPinnedAtIsNotNull,
ApiException.pinLimit. Android: apiErrorText по коду показывает «Можно закрепить не больше N
чатов» (strings_pins.xml). Веб: текст для err_pin_limit в api.js (закрепления в вебе пока нет).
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
bumped = {}

def note(nid, text):
    n = next(x for x in d['diagrams'][0]['nodes'] if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n['template_version'] = int(n['template_version']) + 1
    bumped[nid] = n['template_version']

svc, repo, ctrl, client = 'arch_svc_chat', 'arch_repo_chat', 'arch_ctrl_chat', 'arch_client'
note(svc, '#254: setChatPinned — лимит MAX_PINNED_CHATS = 10 на пользователя: новое закрепление при '
          '10 закреплённых → ApiException.pinLimit (409 err_pin_limit, details[0] = лимит); повторное '
          'закрепление уже закреплённого — без изменений (pinnedAt не трогаем, событие не шлём); '
          'открепление — всегда; закреплённые сверх лимита до #254 остаются.')
note(repo, '#254: countPinnedChats(userId) — число участий с pinned_at IS NOT NULL '
           '(JpaChatParticipantRepository.countByUserIdAndPinnedAtIsNotNull).')
note(ctrl, '#254: PUT /api/chats/{chatId}/pin может вернуть 409 err_pin_limit (не больше 10 закреплённых чатов).')
note(client, '#254: apiErrorText — для кода err_pin_limit текст «Можно закрепить не больше N чатов» '
             '(strings_pins.xml, обе локали); лента чатов и меню чата показывают его тостом. '
             'Веб: api.js parseError — для err_pin_limit тот же текст (закрепления чатов в вебе пока нет).')

d['changelog'].append({
    'id': 'changelog_254_pin_limit',
    'at': '2026-12-22 21:00:00',
    'kind': 'feat',
    'text': 'Лимит закреплённых чатов (#254): не больше 10 на пользователя. Сервер отклоняет 11-й '
            'ошибкой 409 err_pin_limit, повторное закрепление уже закреплённого ошибкой не считается '
            '(порядок не меняется), открепить можно всегда; если закреплено больше 10 с прошлых '
            'версий, чаты остаются. Android показывает «Можно закрепить не больше 10 чатов», веб '
            'готов к тому же тексту. Тест ChatServiceTest.pinnedChatsLimit.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
