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

/** #741: переопределения выбора приложений активного аккаунта (см. [NowPlayingApps]). */
@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.nowPlayingApps(): Flow<Set<String>> =
    accounts.activeAccountId.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else settings.nowPlayingApps(id)
    }

suspend fun AppContainer.setNowPlayingApps(overrides: Set<String>) {
    val id = accounts.activeAccountId.first() ?: return
    settings.setNowPlayingApps(id, overrides)
}

@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.nowPlayingSeen(): Flow<Set<String>> =
    accounts.activeAccountId.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else settings.nowPlayingSeen(id)
    }

suspend fun AppContainer.markNowPlayingSeen(pkgs: Set<String>) {
    val id = accounts.activeAccountId.first() ?: return
    settings.addNowPlayingSeen(id, pkgs)
}

suspend fun AppContainer.setNowPlayingFlag(enabled: Boolean) {
    val id = accounts.activeAccountId.first() ?: return
    settings.setNowPlayingEnabled(id, enabled)
}
