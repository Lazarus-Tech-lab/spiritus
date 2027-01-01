// #736: бот-сценарий на Telegraf 4 против Bot API Spiritus (см. driver.py).
const { Telegraf, Markup } = require('telegraf');
const { message } = require('telegraf/filters');
const { URL, TOKEN, agent, download, sha256, escapeHtml, sleep, COMMANDS, fail } = require('./common');

// #740: file_id своего документа (для inline-результата) и последний chosen_inline_result
const state = { fileId: null, chosen: null };

const bot = new Telegraf(TOKEN, { telegram: { apiRoot: URL, agent } });

bot.command('buttons', (ctx) => ctx.reply('Выбор', Markup.inlineKeyboard([
  [Markup.button.callback('A', 'pick:A'), Markup.button.callback('B', 'pick:B')],
])));

bot.command('edit', async (ctx) => {
  const m = await ctx.reply('v1');
  await ctx.telegram.editMessageText(m.chat.id, m.message_id, undefined, 'v2');
});

bot.command('delete', async (ctx) => {
  const m = await ctx.reply('temp');
  await sleep(1200);
  if (await ctx.telegram.deleteMessage(m.chat.id, m.message_id) !== true) throw new Error('deleteMessage != true');
  await ctx.reply(`deleted:${m.message_id}`);
});

bot.on(message('document'), async (ctx) => {
  const doc = ctx.message.document;
  const link = await ctx.telegram.getFileLink(doc.file_id);
  const data = await download(link.href);
  if (data.length !== doc.file_size) throw new Error(`size ${data.length} != ${doc.file_size}`);
  const sent = await ctx.replyWithDocument({ source: data, filename: `back-${doc.file_name}` }, { caption: `sha256:${sha256(data)}` });
  state.fileId = sent.document.file_id;
});

bot.command('chosen', (ctx) => ctx.reply(`chosen:${state.chosen}`));

bot.on(message('text'), (ctx) => ctx.reply(`<b>echo</b>: ${escapeHtml(ctx.message.text)}`, {
  parse_mode: 'HTML', reply_parameters: { message_id: ctx.message.message_id },
}));

bot.on('callback_query', async (ctx) => {
  const data = ctx.callbackQuery.data;
  await ctx.answerCbQuery(`got ${data}`);
  await ctx.editMessageText(`picked ${data.split(':')[1]}`);
});

bot.on('inline_query', (ctx) => ctx.answerInlineQuery([{
  type: 'article', id: 'r1', title: 'Upper',
  input_message_content: { message_text: ctx.inlineQuery.query.toUpperCase() },
}].concat(state.fileId ? [{ type: 'document', id: 'r2', title: 'Doc', document_file_id: state.fileId }] : []),
{ cache_time: 0 }));

bot.on('chosen_inline_result', (ctx) => {
  state.chosen = `${ctx.chosenInlineResult.result_id}:${ctx.chosenInlineResult.query}`;
});

bot.catch(fail);

(async () => {
  const me = await bot.telegram.getMe();
  if (!me.is_bot || !me.username) throw new Error(`getMe: ${JSON.stringify(me)}`);
  await bot.telegram.setMyCommands(COMMANDS);
  bot.launch({ allowedUpdates: ['message', 'callback_query', 'inline_query', 'chosen_inline_result'] })
    .catch((e) => { fail(e); process.exit(1); });
  console.log('READY', me.username);
})().catch((e) => { fail(e); process.exit(1); });

process.once('SIGTERM', () => bot.stop('SIGTERM'));
