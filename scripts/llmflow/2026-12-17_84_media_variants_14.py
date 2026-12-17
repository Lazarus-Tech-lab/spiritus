"""#84 (этап 1) + #14: варианты изображений (thumb/preview/original), кружок без отдельного окна."""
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

def note_in(coll, nid, text, version_key='template_version'):
    n = next(x for x in coll if x['id'] == nid)
    n['notes'] = ((n.get('notes') or '').rstrip() + ' ' + text).strip()
    n[version_key] = int(n[version_key]) + 1
    bumped[nid] = n[version_key]

def note(nid, text):
    return note_in(d['diagrams'][0]['nodes'], nid, text)

# #84 этап 1: варианты изображений
note('arch_client', 'Android (#84): пузырь картинки грузит миниатюру (/content?variant=thumb), просмотрщик — оригинал (variant=original); #14: оверлей кружка без отдельного окна — затемнение чата, круглое превью над полем ввода с таймер-ободом, кружок в ленте круглый, автоплей без звука и тап включает звук.')
note('arch_ctrl_attachment', 'GET /content принимает variant=thumb|preview|original (#84).')
note('arch_svc_attachment', 'getContent(userId, id, variant): thumb → миниатюра, preview (по умолчанию) → processed, original → исходный файл; отсутствие варианта откатывает к следующему (#84).')
note('arch_worker_media', '#84: для IMAGE генерирует preview (≤1280 px) и отдельную миниатюру (≤320 px) с записью thumb_* в attachments; сбой миниатюры не валит таск.')
note_in(d['saved_services'], 'comp_media_worker', 'IMAGE обрабатывается в два варианта: preview + thumb (#84).', 'version')
note_in(d['saved_services'], 'comp_ffmpeg_adapter', 'processImage ограничивает preview 1280 px, processImageThumb делает миниатюру 320 px (#84).', 'version')
note_in(d['db_schema_diagram']['nodes'], 'table_attachments', 'thumb_storage_key/thumb_content_type/thumb_size_bytes — миниатюра изображения (#84).')

d['changelog'].append({'id': 'changelog_84_image_variants_14_inline_circle', 'at': '2026-12-17 05:00:00', 'kind': 'feature',
    'text': 'Android 1.11.8 (#84 этап 1 + #14): изображения отдаются в нескольких разрешениях — медиа-воркер делает preview (≤1280 px) и миниатюру (≤320 px) в thumb_* колонках attachments (V12), GET /content?variant=thumb|preview|original (thumb откатывается к preview/оригиналу); Android грузит thumb в пузыре и оригинал в просмотрщике. #14: оверлей кружка без отдельного окна — затемнение чата, круглое превью над полем ввода с таймер-ободом, кружок в ленте круглый, автоплее без звука, тап включает звук (аудиофокус по-прежнему только при звуке).'})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
