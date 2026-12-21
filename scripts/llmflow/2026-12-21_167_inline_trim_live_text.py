"""#167: Обрезка видео — прямо под видео в окне отправки; в редакторе фото текст набирается поверх картинки без отдельного окна, «Готово» — справа внизу (#167)."""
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

note('arch_client', '#167: обрезка видео встроена под превью в окне отправки (ui/VideoTrimBar.kt: полоса из 8 кадров + RangeSlider, превью крутит выбранный отрезок; резка при «Отправить»/«Отправить как файлы», VideoTrimDialog удалён). Редактор фото: «Готово» — круглая кнопка справа внизу; надпись набирается вживую поверх фото — тап создаёт её и поднимает клавиатуру (скрытое поле пишет в слой, мигающий курсор), «Готово» на клавиатуре или тап мимо завершают, пустая удаляется; окно редактора с отступами под клавиатуру.')

d['changelog'].append({
    'id': 'changelog_167_inline_trim_live_text',
    'at': '2026-12-21 22:23:43',
    'kind': 'feat',
    'text': 'Обрезка видео — прямо под видео в окне отправки; в редакторе фото текст набирается поверх картинки без отдельного окна, «Готово» — справа внизу (#167).'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
