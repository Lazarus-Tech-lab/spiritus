---
paths:
  - "**/pom.xml"
  - "**/build.gradle.kts"
  - "spiritus-web/package.json"
  - ".github/**"
  - "docker-compose*.yml"
  - "scripts/**"
  - "nginx/**"
---

# Сборка, тесты, CI

## Команды
```bash
# Быстрые гейты (только затронутые слои; вывод свёрнут, логи в .harness/logs/)
bash scripts/harness/gate.sh            # auto: по diff против origin/master
bash scripts/harness/gate.sh all        # всё
bash scripts/harness/gate.sh android    # или backend / notification / media / web / llmflow

# Бэкенд
mvn -B -ntp -pl spiritus-app -am test
mvn -pl spiritus-app -am test -Dtest=MessageServiceTest

# Android (нужен ANDROID_HOME, по умолчанию ~/Android/Sdk)
bash scripts/harness/gradle.sh testDebugUnitTest assembleDebug   # агентам — только так: общая очередь Gradle на все worktree (#474)

# Web
cd spiritus-web && npm ci && npm test && npm run build && npm run dev

# Весь стек
docker compose up --build
docker compose up -d postgres redis rabbitmq   # инфраструктура для локального бэка
mvn -pl spiritus-app spring-boot:run
```

Окружение: Linux, JDK 21, maven, ffmpeg, Android SDK в `~/Android/Sdk`. Старая инструкция «Windows + Docker для Maven» больше не нужна; если понадобится — `docker run maven:3.9-eclipse-temurin-21` (ffmpeg ставить в контейнер).

## CI (подробно — docs/DEPLOY.md)
- `.github/workflows/build.yml` — каждый push и PR: `mvn verify` (Java 21, с ffmpeg), Android `testDebugUnitTest assembleDebug`, web `npm run build`, сборка Docker-образов без публикации.
- `.github/workflows/release.yml` — после зелёного build на `master`: образы в `ghcr.io`, подписанный APK в Release `android-v<versionName>`, опциональный deploy по SSH.
- Сервер: `docker-compose.prod.yml` + `scripts/server-update.sh` по systemd-таймеру (`scripts/systemd/`).
- **Master автоматически уезжает на сервер и в приложения.** Любой мёрж в master — это релиз.

## Пробелы, которые CI не закрывает
- Android: нет инструментальных тестов (`androidTest`), UI проверяется Robolectric и руками на устройстве. См. `docs/harness/SMOKE.md`.
- Web: один тестовый файл (`src/lib/textStyles.test.js`).
- Перед релизом Android — запуск на устройстве или эмуляторе (см. rules/android.md, `StartupTest`).
