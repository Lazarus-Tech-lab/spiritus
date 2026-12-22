"""#288: правка своего сообщения в поле ввода.

Android: «Изменить» в меню своего сообщения переносит текст в поле ввода (вместо диалога),
над полем — плашка «Редактирование» (карандаш + текст сообщения); тап по плашке — к сообщению
(jumpTo), ✕/«Назад» — отмена с возвратом набранного до правки, кнопка-галочка — сохранить
(editMessage; без изменений — просто выход). Черновик во время правки не перезаписывается.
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
    ' #288: правка своего сообщения — в поле ввода (ChatScreen.startEditing/saveEditing/cancelEditing), плашка '
    '«Редактирование» над полем (ComposerView.setReply(editing = true), тап — jumpTo к сообщению), кнопка-галочка '
    'сохраняет, ✕/«Назад» отменяют с возвратом набранного до правки; черновик во время правки не трогается.')
n['template_version'] = int(n['template_version']) + 1
el['arch_client']['expected_version'] = n['template_version']
d['changelog'].append({
    'id': 'changelog_288_edit_in_composer',
    'at': '2026-12-23 02:30:00',
    'kind': 'feat',
    'text': 'Своё сообщение редактируется прямо в поле ввода: над полем плашка «Редактирование», тап по ней — к '
            'сообщению, галочка сохраняет, крестик или «Назад» отменяют (#288).'
})
save(LF, d)
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print('arch_client', n['template_version'], 'spec', m['intent']['project_info']['spec_version'])
