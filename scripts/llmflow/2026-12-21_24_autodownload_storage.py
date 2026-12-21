"""#24 (B11): автозагрузка медиа и экран «Память».

Android (клиент, бэкенд не менялся): политика автозагрузки Wi-Fi/мобильная сеть ×
фото/видео/файлы + лимит размера (core/MediaAutoDownload.kt, экран
ui/AutoDownloadSettings.kt, Dest.AutoDownload); применение в ленте (видео по тапу),
документах (авто-кэш) и просмотрщике фото (кнопка «Скачать»). Экран «Данные и память»:
разбивка кэша по типам и по чатам (StorageStats + CacheUsageReader поверх Room-кэша),
автоочистка старше N дней (core/CacheCleaner.kt, старт процесса, не чаще 6 ч).
Строки в strings_autodownload.xml (обе локали). Версия Android 1.19.1 → 1.20.0
(versionCode 36 → 37).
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

note('arch_client',
     '#24 (B11): автозагрузка медиа и «Память». Политика в core/MediaAutoDownload.kt: '
     'AutoDownloadConfig (wifi/mobile × PHOTO/VIDEO/FILE + limitMb, 0 — без лимита; дефолт — '
     'по Wi-Fi всё, по мобильной только фото, лимит 100 МБ), NetworkInfo.isWifi по '
     'ConnectivityManager (свежее значение при смене сети — rememberIsWifi). Применение: '
     'видео в ленте (VideoBubble: пока не скачано и автозагрузка выключена/лимит/сбой — кнопка '
     '«Скачать» с размером, ручной старт через FileDownloads с прогрессом/паузой/отменой), '
     'документы (AttachmentViewInner: авто-кэш при разрешении, иначе как раньше по тапу), '
     'полноразмерное фото в MediaViewer (кнопка «Скачать» вместо молчаливой загрузки); '
     'миниатюры ленты, стикеры и голосовые грузятся всегда — они мелкие. Настройки на экране '
     'ui/AutoDownloadSettings.kt (Dest.AutoDownload, пункт в «Настройках»), строки в '
     'strings_autodownload.xml. Экран «Данные и память»: разбивка кэша по типам и по чатам '
     '(core/cache/StorageStats.kt + CacheUsageReader: файлы AttachmentCache/cacheDir '
     'атрибутируются по вложениям сообщений Room-кэша, общий стикер считается один раз, '
     'остальное — «Прочее»), чипы автоочистки 0/7/30/90 дней и кнопка ручной очистки; '
     'core/CacheCleaner.kt гоняет автоочистку на старте процесса не чаще раза в 6 ч. '
     'Версия Android 1.19.1 → 1.20.0 (versionCode 36 → 37); бэкенд и контракт API не менялись.')

d['changelog'].append({
    'id': 'changelog_24_autodownload_storage',
    'at': '2026-12-21 12:00:00',
    'kind': 'feat',
    'text': 'Автозагрузка медиа и память (#24, B11), Android 1.20.0: отдельные настройки '
            'автозагрузки фото/видео/файлов для Wi-Fi и мобильной сети + лимит размера файла '
            '(0/5/10/50/100 МБ; дефолт — по Wi-Fi всё, по мобильной только фото, лимит 100 МБ; '
            'чистая политика AutoDownloadConfig + детектор сети, экран «Автозагрузка медиа»). '
            'Видео в ленте и полноразмерное фото больше не качаются молча, когда это не '
            'разрешено: кнопка «Скачать» с размером и прогрессом; документы при разрешении '
            'кэшируются сами; миниатюры, стикеры и голосовые грузятся всегда. Экран «Данные и '
            'память» доведён: размер кэша по типам и по чатам (атрибуция файлов по вложениям '
            'из Room-кэша, «Прочее» — аватарки/миниатюры/чужие файлы), автоочистка старше '
            'N дней (0/7/30/90) с запуском на старте приложения (не чаще раза в 6 ч) и ручной '
            'очисткой с числом удалённых файлов. Бэкенд и контракт API не менялись.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
