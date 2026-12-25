package ru.spiritus.android.nowplaying

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import ru.spiritus.android.AppContainer

/** #573: флаг «Показывать, что я слушаю» активного аккаунта (на аккаунт, не на устройство). */
@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.nowPlayingFlag(): Flow<Boolean> =
    accounts.activeAccountId.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(false) else settings.nowPlayingEnabled(id)
    }

suspend fun AppContainer.setNowPlayingFlag(enabled: Boolean) {
    val id = accounts.activeAccountId.first() ?: return
    settings.setNowPlayingEnabled(id, enabled)
}
