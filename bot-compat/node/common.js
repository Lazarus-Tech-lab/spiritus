// #736: общее для Node-ботов: адрес, токен, доверие самоподписанному сертификату, скачивание файла.
const fs = require('fs');
const https = require('https');
const crypto = require('crypto');

const URL = process.env.SPIRITUS_URL.replace(/\/+$/, '');
const TOKEN = process.env.BOT_TOKEN;
// Доверяем только сертификату сервера (cert.pem из /api/server-cert.pem).
const agent = new https.Agent({ ca: fs.readFileSync(process.env.SPIRITUS_CA), keepAlive: true });

function download(url) {
  return new Promise((resolve, reject) => {
    https.get(url, { agent }, (res) => {
      if (res.statusCode !== 200) { res.resume(); reject(new Error(`HTTP ${res.statusCode} ${url}`)); return; }
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve(Buffer.concat(chunks)));
    }).on('error', reject);
  });
}

const sha256 = (buf) => crypto.createHash('sha256').update(buf).digest('hex');
const escapeHtml = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const COMMANDS = [
  { command: 'buttons', description: 'кнопки' },
  { command: 'edit', description: 'правка' },
  { command: 'delete', description: 'удаление' },
];

function fail(err) {
  console.log('BOT_ERROR', err && err.stack ? err.stack : err);
}

module.exports = { URL, TOKEN, agent, download, sha256, escapeHtml, sleep, COMMANDS, fail };
