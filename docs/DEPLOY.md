# Сборка, публикация и автообновление

```
любая ветка ──push──► build.yml: тесты + сборка (APK и web — артефакты Actions)
                        │
master ───push──► build.yml ✓ ──► release.yml
                                   ├─ образы → ghcr.io/<owner>/spiritus-*:latest | <версия> | sha-<коммит>
                                   ├─ APK → GitHub Release android-v<versionName> (если версия новая)
                                   └─ deploy по SSH (если заданы секреты DEPLOY_*)
сервер ── таймер каждые 5 мин ──► scripts/server-update.sh: git pull + compose pull + up -d
телефон ── при входе в приложение (не чаще раза в 6 ч) ──► AppUpdater: есть APK новее? → «Обновить»
```

Сборки идут на **каждой** ветке, а сервер и приложения получают **только то, что попало в основную ветку** (`master`; `main` тоже поддержан на случай переименования).

## 1. Секреты репозитория (один раз, делает владелец)

GitHub → Settings → Secrets and variables → Actions → New repository secret.

### Подпись APK — обязательно для автообновления приложения

Android ставит обновление поверх установленного приложения, **только если подпись совпадает**. Сейчас все APK подписаны debug-ключом владельца (`~/.android/debug.keystore`, так настроен `build.gradle.kts`), поэтому CI должен подписывать **тем же** ключом:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\debug.keystore")) | Set-Clipboard
```

| Секрет | Значение для debug-ключа |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | содержимое буфера после команды выше |
| `ANDROID_KEYSTORE_PASSWORD` | `android` |
| `ANDROID_KEY_ALIAS` | `androiddebugkey` |
| `ANDROID_KEY_PASSWORD` | `android` |

> Лучше со временем завести настоящий release-ключ (`keytool -genkeypair -v -keystore spiritus-release.jks -alias spiritus -keyalg RSA -keysize 4096 -validity 10000`) и положить его в эти же секреты. Минус: один раз придётся удалить старое приложение и поставить новое вручную (подпись другая). Ключ хранить в надёжном месте — без него обновления станут невозможны.

Без этих секретов APK просто не публикуется (в логе будет предупреждение), всё остальное работает.

### Deploy по SSH — необязательно

Если хочется, чтобы сервер обновлялся сразу после публикации, а не в течение 5 минут:

| Секрет | Пример |
|---|---|
| `DEPLOY_HOST` | `spiritus.example.com` |
| `DEPLOY_USER` | `deploy` |
| `DEPLOY_SSH_KEY` | приватный ключ (отдельный, только для деплоя) |
| `DEPLOY_PATH` | `/opt/spiritus` (по умолчанию) |
| `DEPLOY_PORT` | `22` (по умолчанию) |

## 2. Сервер (один раз)

Нужны Docker с Compose ≥ 2.24 и git.

```bash
sudo git clone https://github.com/Lazarus-Tech-lab/spiritus.git /opt/spiritus
cd /opt/spiritus
cp .env.example .env
# в .env обязательно: JWT_SECRET=$(openssl rand -base64 48)
# в .env для Bot API: BOT_INTERNAL_SECRET=$(openssl rand -base64 32) — общий секрет spiritus-bot-api и spiritus-app (#714);
#   пусто — sendMessage у ботов не работает (app отвечает 403 на /internal/**), остальное работает; nginx отдаёт /internal/ -> 404
# сертификат nginx: nginx/certs/server.crt и server.key (как сейчас)

./scripts/server-update.sh          # первый запуск: скачает образы и поднимет всё

sudo cp scripts/systemd/spiritus-update.* /etc/systemd/system/
# если репозиторий не в /opt/spiritus — поправить пути в spiritus-update.service
sudo systemctl daemon-reload
sudo systemctl enable --now spiritus-update.timer
journalctl -u spiritus-update.service -f     # лог обновлений
```

- Образы в GHCR публичные, если публичен репозиторий. Если пакеты окажутся приватными — `docker login ghcr.io` на сервере с токеном `read:packages` или открыть видимость пакетов в настройках GitHub.
- Закрепить версию вместо `latest`: в `.env` `SPIRITUS_TAG=1.1.0` (или `sha-<коммит>`).
- Откат: `SPIRITUS_TAG=<прошлая версия>` в `.env` → `./scripts/server-update.sh`. Миграции Flyway вперёд-только — откат бэкенда через миграцию невозможен, только через восстановление БД.
- Локальные правки в рабочей копии сервера ломают fast-forward — всё серверное держать в `.env` и `nginx/certs/` (они в `.gitignore`).

### TURN/STUN (coturn, звонки, #464)

Сервис `coturn` в `docker-compose.yaml` (`network_mode: host`). Переменные `.env`:

| Переменная | Назначение |
|---|---|
| `TURN_SECRET` | общий секрет HMAC (`openssl rand -base64 32`); им бэкенд подписывает временные учётки |
| `TURN_EXTERNAL_IP` | статический публичный IP сервера |
| `TURN_TTL_SECONDS` | срок учётки, по умолчанию 3600 |

Пока `TURN_SECRET`/`TURN_EXTERNAL_IP` пусты, coturn простаивает (TURN не работает), а `GET /api/calls/ice-servers` отдаёт пустой список. Владелец открывает порты: **3478 UDP+TCP**, **5349 TCP** (TURNS, сертификат `nginx/certs/server.crt` — тот же самоподписанный), **49160–49200 UDP** (relay). Образ coturn работает от `nobody`: если `nginx/certs/server.key` недоступен на чтение (права 600, владелец root), TURNS на 5349 не поднимется — дайте чтение узкой группе (напр. `chgrp nogroup server.key && chmod 640 server.key`; имя группы `nobody` в образе может отличаться) или держите отдельную копию ключа для coturn; без TURNS работает 3478. Relay в приватные сети, на собственный `TURN_EXTERNAL_IP` и multicast запрещён, анонимного доступа нет (только `use-auth-secret`).

### Боты (#689)

| Переменная | Значение |
|---|---|
| `SPIRITUS_PUBLIC_URL` | внешний адрес сервера **со схемой и портом**, например `https://203.0.113.10:7788` (порт — ваш `HTTPS_PORT`; при 443 порт можно не писать). `@botfather` даёт по нему ссылку на сертификат `<адрес>/api/server-cert.pem`; пусто — в ответе заготовка `https://<адрес сервера>/…` |

Переменная задаётся в `.env` и попадает в `spiritus-app` через `docker-compose.yaml`; прод-оверлей (`docker-compose.prod.yml`) запускается поверх него, отдельно в нём ничего прописывать не нужно.

Боты добавили **правки compose и nginx**: сервис `spiritus-bot-api`, маршруты nginx `/bot…` и `/file/bot…`, монтирование `nginx/certs/server.crt` (только чтение) в `spiritus-app`. Watchtower обновляет только образы — если сервер обновляется только им, после мёржа этих правок один раз выполнить в git-копии на сервере:

```bash
git pull
docker compose -f docker-compose.yaml -f docker-compose.prod.yml up -d
```

(`scripts/server-update.sh` по таймеру делает это сам.)

## 3. Как выпустить обновление

1. Работа идёт в ветках, CI проверяет каждый push.
2. Перед мёржем в `master`:
   - менялся бэкенд → поднять версию в `pom.xml` (см. `CLAUDE.md`);
   - менялось Android-приложение и его нужно раздать → поднять `versionCode` **и** `versionName` в `spiritus-android/app/build.gradle.kts`. Без подъёма версии релиз не создаётся (он уже есть).
3. Мёрж в `master` → через ~5–10 минут сервер на новой версии, приложения предложат обновиться при следующем открытии.

## 4. Приложение

- Проверка: при возврате в приложение, не чаще раза в 6 часов, через GitHub API (`/repos/<repo>/releases`), берётся APK с наибольшим `versionCode` из имени `spiritus-<versionName>-<versionCode>.apk`.
- Вместе с APK релиз публикует `spiritus-<versionName>-<versionCode>-mapping.txt` (R8 mapping, #536) — для расшифровки трейсов: `retrace mapping.txt trace.txt`.
- Ручная проверка: в настройках Android пункт «Проверить обновления» запускает проверку сразу, игнорируя «Позже» и интервал (поиск идёт с `respectPostpone = false`).
- «Позже» — не напоминать об этой версии до выхода следующей.
- Первое обновление попросит разрешение «Установка неизвестных приложений» для Spiritus — это системное требование Android.
- Репозиторий для проверки задаётся при сборке (`SPIRITUS_UPDATE_REPO`, по умолчанию `Lazarus-Tech-lab/spiritus`).
