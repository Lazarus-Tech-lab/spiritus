package ru.spiritus.android.legacy

import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.legacy.theme.SpiritusTheme

/**
 * Временный мост (#253): экран, ещё не перенесённый на View, показывается внутри нового
 * навигатора через ComposeView. По мере переноса ветки [legacyScreen] удаляются;
 * когда их не останется — пакет legacy и Compose удаляются целиком.
 */
class LegacyScreen(
    override val dest: Dest?,
    private val content: @Composable (vm: MainViewModel, nav: LegacyNav) -> Unit,
) : AppScreen() {
    override fun build(): View = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        val nav = object : LegacyNav {
            override fun push(dest: Dest) = open(dest)
            override fun pop() = close()
            override fun replaceRoot(dest: Dest) = app.replaceRoot(dest)
            override fun clearToMain() = app.clearToMain()
            override fun certDetails() = app.showCertDetails()
            override fun checkUpdates() = app.checkUpdates()
            override fun replaceSelf(dest: Dest) = app.replace(this@LegacyScreen, dest)
        }
        setContent { LegacyTheme(vm) { content(vm, nav) } }
    }
}

interface LegacyNav {
    fun push(dest: Dest)
    fun pop()
    fun replaceRoot(dest: Dest)
    fun clearToMain()
    fun certDetails()
    fun checkUpdates()
    /** Заменить текущий экран другим (поиск по чату → чат с подсветкой). */
    fun replaceSelf(dest: Dest)
}

@Composable
fun LegacyTheme(vm: MainViewModel, content: @Composable () -> Unit) {
    val palette by vm.themePalette.collectAsState()
    val mode by vm.themeMode.collectAsState()
    val night by vm.nightSchedule.collectAsState()
    val scale by vm.textScale.collectAsState()
    SpiritusTheme(palette, mode, night.first, night.second, scale) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
    }
}

/** Экран для места назначения, ещё живущий на Compose; null — уже перенесён на View. */
fun legacyScreen(dest: Dest): AppScreen? = when (dest) {
    is Dest.Chat -> LegacyScreen(dest) { vm, nav ->
        ChatScreen(
            vm = vm, chatId = dest.chatId, highlightMessageId = dest.highlightId,
            onBack = nav::pop,
            onOpenInfo = { nav.push(Dest.ChatInfo(dest.chatId)) },
            onOpenComments = { postId, preview -> nav.push(Dest.Comments(dest.chatId, postId, preview)) },
            onOpenUser = { nav.push(Dest.UserProfile(it)) },
            onSearchInChat = { nav.push(Dest.SearchInChat(dest.chatId)) },
            onSearchQuery = { q -> nav.push(Dest.SearchInChat(dest.chatId, q)) },
            onForward = { ids -> nav.push(Dest.ForwardPicker(dest.chatId, ids)) },
            onOpenStickerPack = { nav.push(Dest.StickerPack(it)) },
        )
    }
    is Dest.Comments -> LegacyScreen(dest) { vm, nav ->
        CommentsScreen(vm, dest.chatId, dest.postId, dest.postPreview, nav::pop) { nav.push(Dest.UserProfile(it)) }
    }
    Dest.Stickers -> LegacyScreen(dest) { vm, nav -> StickersScreen(vm, nav::pop) { nav.push(Dest.StickerPack(it)) } }
    is Dest.StickerPack -> LegacyScreen(dest) { vm, nav ->
        StickerPackScreen(vm, dest.packId, nav::pop) { nav.push(Dest.StickerEditor(dest.packId)) }
    }
    is Dest.StickerEditor -> LegacyScreen(dest) { vm, nav -> StickerEditorScreen(vm, dest.packId, nav::pop) }
    else -> null
}
