"""#259: сообщение «подпрыгивало» при отправке.

Android: строка очереди (OutboxView) теперь выглядит как обычный пузырь — BubbleTextLayout с
временем и часиками вместо галочки, без строки «Отправляется… Отмена» (отмена — по удержанию с
подтверждением, OutboxActions.askCancel); строка «Не отправлено · Повторить · Удалить» — только
при ошибке. Ушедшая на сервер строка держит место до появления сообщения в ленте (≤ 2 с,
ChatScreen.sentRows) — подмена без изменения высоты и пустого кадра.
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
    ' #259: отправка без «подпрыгивания» — OutboxView как обычный пузырь (BubbleTextLayout, время + часики), '
    'без строки статуса при отправке (отмена — удержанием), ушедшая строка держит место до появления '
    'сообщения в ленте (ChatScreen.sentRows, ≤ 2 с).')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_259_send_jump',
    'at': '2026-12-23 05:00:00',
    'kind': 'fix',
    'text': 'Сообщение больше не подпрыгивает при отправке: пока уходит — обычный пузырь с часиками, отмена — '
            'по удержанию; замена на отправленное без сдвига ленты (#259).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
