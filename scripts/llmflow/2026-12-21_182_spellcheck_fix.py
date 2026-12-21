"""#182: проверка правописания в чатах не подсвечивала ошибки вообще.

Причина: сессия создавалась внутри withContext(Dispatchers.IO), а устаревший перегруз
TextServicesManager.newSpellCheckerSession делает new HandlerExecutor(new Handler()) на
вызывающем потоке — на потоке без Looper Handler() бросает RuntimeException, он глотался
в catch (RuntimeException) → session всегда null → ranges всегда пусты.
Фикс: сессия создаётся на потоке с Looper (главный), язык берётся из настроек
проверяющего (locale=null при referToSpellCheckerLanguageSettings), правило «слово с
ошибкой» приведено к системному TextView, проверки идут последовательно (очередь,
один запрос в полёте), причина отказа пишется в logcat один раз.
Без подъёма версии Android: фикс поедет в следующий релиз вместе с незакрытыми ветками.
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
     '#182: проверка правописания в чатах (ui/SpellCheck.kt) снова работает. Сессия '
     'SpellCheckerSession создаётся на потоке с Looper — устаревший перегруз '
     'TextServicesManager.newSpellCheckerSession строит Handler на вызывающем потоке, а на '
     'Dispatchers.IO луппера нет, RuntimeException глотался в catch и session оставалась '
     'null (подчёркиваний не было ни на русском, ни на английском). Язык сессии берётся из '
     'настроек проверяющего (locale=null при referToSpellCheckerLanguageSettings=true, как '
     'у системного TextView), а не из Locale.getDefault(). Правило подсветки — как у '
     'android.widget.SpellChecker: isMisspelled(attrs) = !IN_THE_DICTIONARY && '
     '(LOOKS_LIKE_TYPO || LOOKS_LIKE_GRAMMAR_ERROR || HAS_RECOMMENDED_SUGGESTIONS), '
     'раньше подсвечивались и слова, к которым проверяющий не высказался (attrs == 0). '
     'Проверки выполняются последовательно: конфликтный текст складывается в Channel.CONFLATED, '
     'в полёте один запрос, ответ применяется только если его текст совпал с проверяемым; '
     'причина отказа сессии пишется в logcat (тег SpellCheck) один раз. Строки и API не '
     'менялись, версия Android не поднималась.')

d['changelog'].append({
    'id': 'changelog_182_spellcheck_fix',
    'at': '2026-12-21 13:40:00',
    'kind': 'fix',
    'text': 'Проверка правописания в чатах (#182): красное подчёркивание не появлялось '
            'ни на русском, ни на английском. Сессия создавалась на потоке без Looper, '
            'фреймворк бросал RuntimeException, он глотался — session была всегда null. '
            'Теперь сессия создаётся на главном потоке, язык берётся из настроек '
            'проверяющего, правило подсветки совпадает с системным TextView, проверки '
            'идут последовательно (очередь + один запрос в полёте), отказ логируется в '
            'logcat. Тесты SpellCheckLogicTest: правило isMisspelled (9 проверок). '
            'Версия Android не поднималась.'
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
