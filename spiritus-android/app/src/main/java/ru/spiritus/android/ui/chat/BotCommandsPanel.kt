package ru.spiritus.android.ui.chat

import android.widget.LinearLayout
import ru.spiritus.android.core.commandInsertText
import ru.spiritus.android.data.BotCommandResponse
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.weight

/** Сколько команд показываем в подсказке одновременно (остальные — по уточнению префикса). */
const val BOT_COMMANDS_SHOWN = 6

/** #692: подсказки команд ботов над полем ввода; [onPick] получает текст для вставки (`/cmd` или `/cmd@bot`). */
fun renderBotCommands(panel: LinearLayout, items: List<BotCommandResponse>, group: Boolean, onPick: (String) -> Unit) {
    panel.removeAllViews()
    panel.visible = items.isNotEmpty()
    for (c in items.take(BOT_COMMANDS_SHOWN)) {
        panel.hbox {
            minimumHeight = 48.dp
            pad(16.dp, 4.dp, 16.dp, 4.dp)
            gravity = android.view.Gravity.CENTER_VERTICAL
            text("/" + c.command.removePrefix("/"), Type.Tab) { singleLine(); color { it.link } }
            vbox(0, WRAP) {
                weight = 1f; margins(start = 10.dp)
                val desc = c.description?.takeIf { it.isNotBlank() }
                if (desc != null) text(desc, Type.Subtitle) { singleLine(); color { it.muted } }
                if (group && !c.botUsername.isNullOrBlank()) text("@" + c.botUsername, Type.Caption) { singleLine(); color { it.muted } }
            }
            clickable { onPick(commandInsertText(c, group)) }
        }
    }
    Theme.apply(panel)
}
