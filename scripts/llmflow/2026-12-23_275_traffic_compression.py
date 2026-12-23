#!/usr/bin/env python3
"""#275: сжатие трафика (gzip на nginx + server.compression) и фронт через nginx на `/`.

vite-прокси убран: фронт и API один origin (nginx `/` -> spiritus-web:9845,
`/api/**` -> бэк). Клиенты (OkHttp, браузер) gzip уже умеют сами.
Запуск: python scripts/llmflow/2026-12-23_275_traffic_compression.py .
"""
import json
import sys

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


note('arch_nginx', '#275: gzip на периметре (gzip on, gzip_proxied any, min 1024, comp 5, '
     'types json/plain/css/js/svg; text/event-stream и медиа не сжимаются; gzip_vary on) и '
     'location / -> spiritus-web:9845 (vite preview, статика фронтенда; /api/** и swagger выше '
     'по приоритету). Двойного сжатия с server.compression у бэка нет — nginx пропускает ответы '
     'с Content-Encoding. backend 1.24.0.')

note('arch_client', '#275: веб-клиент больше не использует vite-прокси — фронт и API один origin '
     '(nginx `/` -> spiritus-web, `/api/**` -> бэк; порт 9845 наружу не публикуется). '
     'VITE_API_PROXY_TARGET/VITE_SSE_PROXY_TARGET убраны из vite.config.js и docker-compose; '
     '`npm run dev` без стека API не видит. Android не менялся (OkHttp gzip шлёт сам).')

d['changelog'].append({
    'id': 'changelog_275_traffic_compression',
    'at': '2026-12-23 09:15:00',
    'kind': 'feat',
    'text': 'Сжатие трафика и один origin для веба (#275): gzip на nginx + server.compression '
            'у бэка (JSON ~20x), фронт поднят через nginx на `/`, vite-прокси убран.',
})
save(LF, d)
for k, v in bumped.items():
    el[k]['expected_version'] = v
m['intent']['project_info']['spec_version'] += 1
save(MF, m)
print(bumped, 'spec', m['intent']['project_info']['spec_version'])
