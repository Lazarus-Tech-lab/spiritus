# #736: образ раннера — Python-библиотеки (python-telegram-bot, aiogram) и Node-библиотеки (Telegraf, grammY)
# с закреплёнными версиями (python/requirements.txt, node/package-lock.json).
FROM node:20-bookworm-slim AS node
WORKDIR /compat/node
COPY node/package.json node/package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund

FROM python:3.12-slim
COPY --from=node /usr/local/bin/node /usr/local/bin/node
WORKDIR /compat
COPY python/requirements.txt python/requirements.txt
RUN pip install --no-cache-dir -r python/requirements.txt
COPY --from=node /compat/node/node_modules node/node_modules
COPY driver.py ./
COPY python/*.py python/
COPY node/*.js node/
ENTRYPOINT ["python3", "-u", "driver.py"]
