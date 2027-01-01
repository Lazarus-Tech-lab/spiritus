"""#736: бот-сценарий на aiogram 3 против Bot API Spiritus (см. driver.py)."""
import asyncio
import hashlib
import html
import os
import ssl

from aiogram import Bot, Dispatcher, F
from aiogram.client.session.aiohttp import AiohttpSession
from aiogram.client.telegram import TelegramAPIServer
from aiogram.filters import Command
from aiogram.types import (BotCommand, BufferedInputFile, CallbackQuery, ErrorEvent, InlineKeyboardButton,
                           ChosenInlineResult, InlineKeyboardMarkup, InlineQuery, InlineQueryResultArticle,
                           InlineQueryResultCachedDocument, InputTextMessageContent,
                           ChatMemberUpdated, Message, ReplyParameters)

URL = os.environ["SPIRITUS_URL"].rstrip("/")
TOKEN = os.environ["BOT_TOKEN"]

dp = Dispatcher()
# #740: file_id своего документа (для inline-результата) и последний chosen_inline_result
STATE = {"file_id": None, "chosen": None}


@dp.message(Command("buttons"))
async def buttons(m: Message):
    kb = InlineKeyboardMarkup(inline_keyboard=[[InlineKeyboardButton(text="A", callback_data="pick:A"),
                                                InlineKeyboardButton(text="B", callback_data="pick:B")]])
    await m.answer("Выбор", reply_markup=kb)


@dp.message(Command("edit"))
async def edit(m: Message):
    sent = await m.answer("v1")
    await sent.edit_text("v2")


@dp.message(Command("delete"))
async def delete(m: Message):
    sent = await m.answer("temp")
    await asyncio.sleep(1.2)
    assert await sent.delete()
    await m.answer(f"deleted:{sent.message_id}")


@dp.message(F.document)
async def document(m: Message, bot: Bot):
    data = (await bot.download(m.document)).read()
    assert len(data) == m.document.file_size, (len(data), m.document.file_size)
    sent = await m.answer_document(BufferedInputFile(data, filename="back-" + m.document.file_name),
                                   caption="sha256:" + hashlib.sha256(data).hexdigest())
    STATE["file_id"] = sent.document.file_id


@dp.message(Command("chosen"))
async def chosen(m: Message):
    await m.answer("chosen:" + str(STATE["chosen"]))


@dp.message(F.text)
async def echo(m: Message):
    await m.answer(f"<b>echo</b>: {html.escape(m.text)}", parse_mode="HTML",
                   reply_parameters=ReplyParameters(message_id=m.message_id))


@dp.callback_query()
async def on_callback(q: CallbackQuery):
    await q.answer(text=f"got {q.data}")
    await q.message.edit_text("picked " + q.data.split(":")[1])


@dp.inline_query()
async def inline(q: InlineQuery):
    results = [InlineQueryResultArticle(id="r1", title="Upper",
                                        input_message_content=InputTextMessageContent(message_text=q.query.upper()))]
    if STATE["file_id"]:
        results.append(InlineQueryResultCachedDocument(id="r2", title="Doc", document_file_id=STATE["file_id"]))
    await q.answer(results, cache_time=0)


@dp.chosen_inline_result()
async def on_chosen(c: ChosenInlineResult):
    STATE["chosen"] = f"{c.result_id}:{c.query}"


@dp.my_chat_member()
async def on_my_chat_member(event: ChatMemberUpdated, bot: Bot):
    # #698: бота добавили в канал/группу — публикуем пост со своим новым статусом
    await bot.send_message(event.chat.id, "joined:" + event.new_chat_member.status)


@dp.errors()
async def on_error(event: ErrorEvent):
    print("BOT_ERROR", repr(event.exception), flush=True)


async def main():
    session = AiohttpSession(api=TelegramAPIServer.from_base(URL))
    # Самоподписанный сертификат сервера: доверяем только ему (cert.pem из /api/server-cert.pem).
    session._connector_init["ssl"] = ssl.create_default_context(cafile=os.environ["SPIRITUS_CA"])
    bot = Bot(TOKEN, session=session)
    me = await bot.get_me()
    assert me.is_bot and me.username, me
    await bot.set_my_commands([BotCommand(command="buttons", description="кнопки"),
                               BotCommand(command="edit", description="правка"),
                               BotCommand(command="delete", description="удаление")])
    print("READY", me.username, flush=True)
    await dp.start_polling(bot, polling_timeout=10)


if __name__ == "__main__":
    asyncio.run(main())
