# Авторелиз Android APK

Механизм уже в CI: push в `master` → workflow **build** (тесты) → workflow **release**
собирает подписанный APK и создаёт GitHub Release `android-v<versionName>` с ассетом
`spiritus-<versionName>-<versionCode>.apk`. Приложение находит релиз само (AppUpdater)
и предлагает обновиться.

## Секреты (один раз, вручную)

Keystore и его пароли в репозиторий **не попадают** (см. `.gitignore`: `*.jks`, `*.b64`).
В GitHub: Settings → Secrets and variables → Actions → New repository secret ×4:

| Секрет | Значение |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | содержимое `keystore.b64` (`base64 -w0 spiritus-release.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | пароль хранилища |
| `ANDROID_KEY_ALIAS` | алиас ключа (при создании — `spiritus`) |
| `ANDROID_KEY_PASSWORD` | пароль ключа |

`spiritus-release.jks` и пароли хранить в менеджере паролей / бэкапе вне репозитория:
потеря keystore = приложения у пользователей больше нельзя обновить поверх
(только переустановка с потерей данных).

## Первый и последующие релизы

1. Поднять `versionName`/`versionCode` в `spiritus-android/app/build.gradle.kts`
   (релиз создаётся один раз на `versionName`; без бампа шаг пропускается).
2. Смержить ветку в `master` (или Actions → `release` → Run workflow вручную).
3. Дождаться зелёного `release`: образы бэкенда в GHCR + APK в GitHub Release.

## Нюансы

- Локальная сборка без env-переменных подписывается debug-keystore: такой APK
  можно ставить поверх debug-сборок, но **не** поверх официального релиза
  (и наоборот) — подпись разная.
- `SPIRITUS_UPDATE_REPO` в CI выставляется автоматически из репозитория;
  локально по умолчанию `Lazarus-Tech-lab/spiritus`.
