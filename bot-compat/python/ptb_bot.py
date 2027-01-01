"""#736: бот-сценарий на python-telegram-bot против Bot API Spiritus (см. driver.py)."""
import asyncio
import hashlib
import html
import logging
import os
import ssl
import sys
import traceback

from telegram import (BotCommand, InlineKeyboardButton, InlineKeyboardMarkup, InlineQueryResultArticle,
                      InlineQueryResultCachedDocument, InputTextMessageContent, ReplyParameters, Update)
from telegram.ext import (Application, CallbackQueryHandler, ChosenInlineResultHandler, CommandHandler, ContextTypes,
                          InlineQueryHandler, MessageHandler, filters)
from telegram.request import HTTPXRequest

URL = os.environ["SPIRITUS_URL"].rstrip("/")
TOKEN = os.environ["BOT_TOKEN"]
# Самоподписанный сертификат сервера: доверяем только ему (cert.pem из /api/server-cert.pem).
SSL = ssl.create_default_context(cafile=os.environ["SPIRITUS_CA"])


# #740: file_id своего документа (для inline-результата) и последний chosen_inline_result
STATE = {"file_id": None, "chosen": None}

logging.getLogger("httpx").setLevel(logging.WARNING)  # httpx пишет URL с токеном на INFO


def request():
    return HTTPXRequest(httpx_kwargs={"verify": SSL}, read_timeout=60)


async def post_init(app: Application):
    me = await app.bot.get_me()
    assert me.is_bot and me.username, me
    await app.bot.set_my_commands([BotCommand("buttons", "кнопки"), BotCommand("edit", "правка"),
                                   BotCommand("delete", "удаление")])
    print("READY", me.username, flush=True)


async def echo(update: Update, context: ContextTypes.DEFAULT_TYPE):
    m = update.effective_message
    await context.bot.send_message(m.chat_id, f"<b>echo</b>: {html.escape(m.text)}", parse_mode="HTML",
                                   reply_parameters=ReplyParameters(message_id=m.message_id))


async def buttons(update: Update, context: ContextTypes.DEFAULT_TYPE):
    kb = InlineKeyboardMarkup([[InlineKeyboardButton("A", callback_data="pick:A"),
                                InlineKeyboardButton("B", callback_data="pick:B")]])
    await update.effective_message.reply_text("Выбор", reply_markup=kb)


async def on_callback(update: Update, context: ContextTypes.DEFAULT_TYPE):
    q = update.callback_query
    await q.answer(text=f"got {q.data}")
    await q.edit_message_text("picked " + q.data.split(":")[1])


async def edit(update: Update, context: ContextTypes.DEFAULT_TYPE):
    m = await update.effective_message.reply_text("v1")
    await m.edit_text("v2")


async def delete(update: Update, context: ContextTypes.DEFAULT_TYPE):
    m = await update.effective_message.reply_text("temp")
    await asyncio.sleep(1.2)
    assert await m.delete()
    await update.effective_message.reply_text(f"deleted:{m.message_id}")


async def document(update: Update, context: ContextTypes.DEFAULT_TYPE):
    doc = update.effective_message.document
    data = bytes(await (await doc.get_file()).download_as_bytearray())
    assert len(data) == doc.file_size, (len(data), doc.file_size)
    sent = await update.effective_message.reply_document(document=data, filename="back-" + doc.file_name,
                                                         caption="sha256:" + hashlib.sha256(data).hexdigest())
    STATE["file_id"] = sent.document.file_id


async def inline(update: Update, context: ContextTypes.DEFAULT_TYPE):
    q = update.inline_query
    results = [InlineQueryResultArticle(id="r1", title="Upper",
                                        input_message_content=InputTextMessageContent(q.query.upper()))]
    if STATE["file_id"]:
        results.append(InlineQueryResultCachedDocument(id="r2", title="Doc", document_file_id=STATE["file_id"]))
    await q.answer(results, cache_time=0)


async def on_chosen(update: Update, context: ContextTypes.DEFAULT_TYPE):
    c = update.chosen_inline_result
    STATE["chosen"] = f"{c.result_id}:{c.query}"


async def chosen(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.effective_message.reply_text("chosen:" + str(STATE["chosen"]))


async def on_error(update, context: ContextTypes.DEFAULT_TYPE):
    tb = "".join(traceback.format_exception(context.error)).replace("\n", " | ")
    print("BOT_ERROR", repr(context.error), tb, file=sys.stdout, flush=True)


def main():
    app = (Application.builder().token(TOKEN)
           .base_url(f"{URL}/bot").base_file_url(f"{URL}/file/bot")
           .request(request()).get_updates_request(request())
           .post_init(post_init).build())
    app.add_handler(CommandHandler("buttons", buttons))
    app.add_handler(CommandHandler("edit", edit))
    app.add_handler(CommandHandler("delete", delete))
    app.add_handler(CommandHandler("chosen", chosen))
    app.add_handler(ChosenInlineResultHandler(on_chosen))
    app.add_handler(MessageHandler(filters.Document.ALL, document))
    app.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, echo))
    app.add_handler(CallbackQueryHandler(on_callback))
    app.add_handler(InlineQueryHandler(inline))
    app.add_error_handler(on_error)
    app.run_polling(allowed_updates=Update.ALL_TYPES, timeout=10)


if __name__ == "__main__":
    main()
