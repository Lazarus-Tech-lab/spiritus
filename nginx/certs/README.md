# Сертификат nginx (dev, самоподписанный)

В репозитории лежит только публичная часть — `server.crt`
(CN=localhost, самоподписанный, срок 14.12.2026 – 11.12.2036).

Приватный ключ `server.key` намеренно **не коммитится**: он добавлен
в корневой `.gitignore` (`nginx/certs/*.key`), иначе push на GitHub
блокирует secret scanning / push protection. Локально ключ уже лежит
в этой папке и `docker compose up` работает как раньше. На чистом
клонировании ключ нужно перевыпустить (перезапишет и crt):

```bash
openssl req -x509 -newkey rsa:2048 -nodes \
  -keyout server.key -out server.crt -days 3650 -subj "/CN=localhost"
```

Перед production-сборкой выпустить настоящий сертификат от доверенного
CA и тоже не коммитить приватный ключ.
