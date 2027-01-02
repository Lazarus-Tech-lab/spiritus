package ru.spiritus.android.core

import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs
import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * A user-configured Spiritus server. The app talks to the API on [apiUrl]
 * (@code spiritus-app behind NGINX) and receives SSE events from [sseUrl]
 * (notification service; defaults to the same origin when behind NGINX).
 */
@Serializable
data class ServerConfig(
    val id: String,
    val apiUrl: String,
    val sseUrl: String
) {
    fun hostLabel(): String = runCatching {
        val u = java.net.URI(apiUrl)
        "${u.host}${if (u.port > 0) ":${u.port}" else ""}"
    }.getOrDefault(apiUrl)
}

/** Local preferences (non-secret): servers, theme, language, onboarding flags. */
class SettingsStore(context: Context) {
    private val Context.dataStore by preferencesDataStore(name = "spiritus_settings")
    private val ds = context.applicationContext.dataStore

    private val json = Json { ignoreUnknownKeys = true }

    private val serversKey = stringPreferencesKey("servers_json")
    private val currentServerKey = stringPreferencesKey("current_server_id")
    /** Палитра темы; до #5 в id был и режим (material_dark, vim:x:dark) — см. ThemePrefs.split. */
    private val themeKey = stringPreferencesKey("theme_id")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val nightFromKey = androidx.datastore.preferences.core.intPreferencesKey("theme_night_from")
    private val nightToKey = androidx.datastore.preferences.core.intPreferencesKey("theme_night_to")
    private val languageKey = stringPreferencesKey("language")
    private val onboardingDoneKey = androidx.datastore.preferences.core.booleanPreferencesKey("onboarding_done")
    private val daemonEnabledKey = androidx.datastore.preferences.core.booleanPreferencesKey("daemon_enabled")
    private val recordModeKey = stringPreferencesKey("record_mode")
    private val textScaleKey = androidx.datastore.preferences.core.floatPreferencesKey("text_scale")
    private val notifDmKey = androidx.datastore.preferences.core.booleanPreferencesKey("notif_dm")
    private val notifGroupKey = androidx.datastore.preferences.core.booleanPreferencesKey("notif_group")
    private val notifChannelKey = androidx.datastore.preferences.core.booleanPreferencesKey("notif_channel")
    private val notifShowTextKey = androidx.datastore.preferences.core.booleanPreferencesKey("notif_show_text")
    private val mediaAutoCleanDaysKey = androidx.datastore.preferences.core.intPreferencesKey("media_auto_clean_days")
    private val emojiRecentsKey = stringPreferencesKey("emoji_recents")
    private val emojiToneKey = stringPreferencesKey("emoji_tone")
    private val reactionRecentsKey = stringPreferencesKey("reaction_recents")
    // #261: какие реакции показывать в быстром ряду меню сообщения (пусто — набор по умолчанию).
    private val reactionSetKey = stringPreferencesKey("reaction_set")
    private val stickerRecentsKey = stringPreferencesKey("sticker_recents")
    private val stickerFavoritesKey = stringPreferencesKey("sticker_favorites")
    // UnifiedPush (#11)
    private val pushEnabledKey = androidx.datastore.preferences.core.booleanPreferencesKey("push_enabled")
    /** #211: прокручивать ленту к последнему сообщению при открытии клавиатуры. */
    /** #468: рингтон входящего звонка (нет значения — системный, "" — без звука) и вибрация. */
    private val callRingtoneKey = stringPreferencesKey("call_ringtone")
    private val callVibrateKey = booleanPreferencesKey("call_vibrate")
    private val callSystemKey = booleanPreferencesKey("call_system_integration")
    private val scrollOnKeyboardKey = androidx.datastore.preferences.core.booleanPreferencesKey("scroll_on_keyboard")
    /** #318: кэш фонов чатов (JSON списка с сервера) — фон виден сразу при старте. */
    private val backgroundsCacheKey = stringPreferencesKey("chat_backgrounds_cache")
    /** #317: подсказки стикеров при вводе одного эмодзи (#169). */
    private val stickerHintsKey = androidx.datastore.preferences.core.booleanPreferencesKey("sticker_hints")
    private val stickerHintsMineOnlyKey = androidx.datastore.preferences.core.booleanPreferencesKey("sticker_hints_mine_only")
    private val emojiSuggestKey = androidx.datastore.preferences.core.booleanPreferencesKey("emoji_suggest")
    private val emojiAutoReplaceKey = androidx.datastore.preferences.core.booleanPreferencesKey("emoji_auto_replace")
    // #253: папки на планшете — «side» (в полосе разделов) или «top» (вкладками, как на телефоне).
    private val tabletFoldersKey = androidx.datastore.preferences.core.stringPreferencesKey("tablet_folders")
    private val pushEndpointIdKey = stringPreferencesKey("push_endpoint_id")
    private val pushDistributorKey = stringPreferencesKey("push_distributor")
    private val pushEndpointUrlKey = stringPreferencesKey("push_endpoint_url")
    private val pushRegistrationIdKey = stringPreferencesKey("push_registration_id")

    val servers: Flow<List<ServerConfig>> = ds.data.map { prefs ->
        val raw = prefs[serversKey] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<ServerConfig>>(raw) }.getOrDefault(emptyList())
    }
    val currentServerId: Flow<String?> = ds.data.map { it[currentServerKey] }
    val themePalette: Flow<String> = ds.data.map { ThemePrefs.split(it[themeKey] ?: ThemeIds.DEFAULT).first }
    val themeMode: Flow<ThemeMode> = ds.data.map {
        ThemeMode.of(it[themeModeKey]) ?: ThemePrefs.split(it[themeKey] ?: ThemeIds.DEFAULT).second ?: ThemeMode.SYSTEM
    }
    /** Ночной интервал режима «по расписанию», минуты от полуночи. */
    val nightSchedule: Flow<Pair<Int, Int>> = ds.data.map {
        (it[nightFromKey] ?: ThemePrefs.DEFAULT_NIGHT_FROM) to (it[nightToKey] ?: ThemePrefs.DEFAULT_NIGHT_TO)
    }
    /** "system", "ru" or "en". */
    val language: Flow<String> = ds.data.map { it[languageKey] ?: "system" }
    val onboardingDone: Flow<Boolean> = ds.data.map { it[onboardingDoneKey] ?: false }
    /** Keep the background SSE daemon running (default on). */
    val daemonEnabled: Flow<Boolean> = ds.data.map { it[daemonEnabledKey] ?: true }
    val callRingtone: Flow<String?> = ds.data.map { it[callRingtoneKey] }
    val callVibrate: Flow<Boolean> = ds.data.map { it[callVibrateKey] ?: true }
    suspend fun setCallRingtone(uri: String?) = ds.edit { if (uri == null) it.remove(callRingtoneKey) else it[callRingtoneKey] = uri }
    suspend fun setCallVibrate(enabled: Boolean) = ds.edit { it[callVibrateKey] = enabled }
    /** #473: регистрировать звонки в системном Telecom (self-managed). По умолчанию выключено. */
    val callSystemIntegration: Flow<Boolean> = ds.data.map { it[callSystemKey] ?: false }
    suspend fun setCallSystemIntegration(enabled: Boolean) = ds.edit { it[callSystemKey] = enabled }
    /** #469: угол миниатюры своего видео в звонке (имя [ru.spiritus.android.core.call.Corner]). */
    val callThumbCorner: Flow<String?> = ds.data.map { it[stringPreferencesKey("call_thumb_corner")] }
    suspend fun setCallThumbCorner(corner: String) = ds.edit { it[stringPreferencesKey("call_thumb_corner")] = corner }
    /** #741: переопределения выбора приложений ("+pkg" / "-pkg", см. NowPlayingApps) на аккаунт. */
    fun nowPlayingApps(accountId: String): Flow<Set<String>> =
        ds.data.map { it[stringSetPreferencesKey("now_playing_apps_a_$accountId")] ?: emptySet() }
    suspend fun setNowPlayingApps(accountId: String, overrides: Set<String>) =
        ds.edit { it[stringSetPreferencesKey("now_playing_apps_a_$accountId")] = overrides }
    /** #741: пакеты, у которых замечена медиасессия (попадают в список «Прочее»). */
    fun nowPlayingSeen(accountId: String): Flow<Set<String>> =
        ds.data.map { it[stringSetPreferencesKey("now_playing_seen_a_$accountId")] ?: emptySet() }
    suspend fun addNowPlayingSeen(accountId: String, pkgs: Set<String>) =
        ds.edit {
            val k = stringSetPreferencesKey("now_playing_seen_a_$accountId")
            val cur = it[k] ?: emptySet()
            if (!cur.containsAll(pkgs)) it[k] = cur + pkgs
        }
    /** #334/#573: показывать собеседникам, что я слушаю — флаг на аккаунт (#491/#492), по умолчанию выкл. */
    fun nowPlayingEnabled(accountId: String): Flow<Boolean> =
        ds.data.map { it[booleanPreferencesKey("now_playing_a_$accountId")] ?: false }
    suspend fun setNowPlayingEnabled(accountId: String, enabled: Boolean) =
        ds.edit { it[booleanPreferencesKey("now_playing_a_$accountId")] = enabled }
    /** #472: режим разделения экрана на планшете (имя [ru.spiritus.android.core.call.SplitSide]). */
    val callSplitSide: Flow<String?> = ds.data.map { it[stringPreferencesKey("call_split_side")] }
    suspend fun setCallSplitSide(side: String) = ds.edit { it[stringPreferencesKey("call_split_side")] = side }
    val scrollOnKeyboard: Flow<Boolean> = ds.data.map { it[scrollOnKeyboardKey] ?: true }
    val stickerHints: Flow<Boolean> = ds.data.map { it[stickerHintsKey] ?: true }
    /** #462: подсказки стикеров только из моих паков (выкл. — предлагаем и публичные неустановленные). */
    val stickerHintsMineOnly: Flow<Boolean> = ds.data.map { it[stickerHintsMineOnlyKey] ?: false }
    suspend fun setStickerHintsMineOnly(enabled: Boolean) = ds.edit { it[stickerHintsMineOnlyKey] = enabled }
    val tabletFolders: Flow<String> = ds.data.map { it[tabletFoldersKey] ?: "side" }
    /** #461: строка подсказок эмодзи над полем ввода (вкл.) и автозамена текстовок/:name: (выкл.). */
    val emojiSuggest: Flow<Boolean> = ds.data.map { it[emojiSuggestKey] ?: true }
    suspend fun setEmojiSuggest(enabled: Boolean) = ds.edit { it[emojiSuggestKey] = enabled }
    val emojiAutoReplace: Flow<Boolean> = ds.data.map { it[emojiAutoReplaceKey] ?: false }
    suspend fun setEmojiAutoReplace(enabled: Boolean) = ds.edit { it[emojiAutoReplaceKey] = enabled }

    suspend fun serversOnce(): List<ServerConfig> = servers.first()
    suspend fun currentServerOnce(): ServerConfig? {
        val list = serversOnce()
        val id = currentServerId.first() ?: return list.firstOrNull()
        return list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }

    suspend fun saveServers(list: List<ServerConfig>) {
        ds.edit { it[serversKey] = json.encodeToString(list) }
    }

    suspend fun upsertServer(server: ServerConfig) {
        val list = serversOnce().toMutableList()
        val idx = list.indexOfFirst { it.id == server.id }
        if (idx >= 0) list[idx] = server else list += server
        saveServers(list)
        if (currentServerId.first() == null) setCurrentServer(server.id)
    }

    suspend fun deleteServer(id: String) {
        val list = serversOnce().filter { it.id != id }
        saveServers(list)
        if (currentServerId.first() == id) {
            ds.edit { it[currentServerKey] = list.firstOrNull()?.id ?: "" }
            if (list.isEmpty()) ds.edit { it.remove(currentServerKey) }
        }
    }

    suspend fun setCurrentServer(id: String) {
        ds.edit { it[currentServerKey] = id }
    }

    suspend fun setThemePalette(palette: String) = ds.edit {
        // Режим из старого id не теряем: фиксируем его отдельным ключом при первой смене палитры.
        if (it[themeModeKey] == null) {
            ThemePrefs.split(it[themeKey] ?: ThemeIds.DEFAULT).second?.let { m -> it[themeModeKey] = m.id }
        }
        it[themeKey] = ThemePrefs.split(palette).first
    }
    suspend fun setThemeMode(mode: ThemeMode) = ds.edit { it[themeModeKey] = mode.id }
    suspend fun setNightSchedule(from: Int, to: Int) = ds.edit {
        it[nightFromKey] = from.coerceIn(0, 24 * 60 - 1); it[nightToKey] = to.coerceIn(0, 24 * 60 - 1)
    }
    suspend fun setLanguage(lang: String) = ds.edit { it[languageKey] = lang }
    suspend fun setOnboardingDone(done: Boolean) = ds.edit { it[onboardingDoneKey] = done }
    suspend fun setDaemonEnabled(enabled: Boolean) = ds.edit { it[daemonEnabledKey] = enabled }
    suspend fun setScrollOnKeyboard(enabled: Boolean) = ds.edit { it[scrollOnKeyboardKey] = enabled }
    /** #697: метка «аккаунт|версия», успешно отправленная серверу. */
    suspend fun lastReportedVersion(): String? = ds.data.first()[stringPreferencesKey("last_reported_version")]
    suspend fun setLastReportedVersion(marker: String) = ds.edit { it[stringPreferencesKey("last_reported_version")] = marker }
    suspend fun backgroundsCacheOnce(): String? = ds.data.first()[backgroundsCacheKey]
    suspend fun setBackgroundsCache(json: String) = ds.edit { it[backgroundsCacheKey] = json }
    suspend fun setStickerHints(enabled: Boolean) = ds.edit { it[stickerHintsKey] = enabled }
    suspend fun setTabletFolders(mode: String) = ds.edit { it[tabletFoldersKey] = mode }

    /** "voice" or "video" — remembered record button mode (spec section 11). */
    val recordMode: Flow<String> = ds.data.map { it[recordModeKey] ?: "voice" }
    suspend fun setRecordMode(mode: String) = ds.edit { it[recordModeKey] = mode }

    val textScale: Flow<Float> = ds.data.map { it[textScaleKey] ?: 1.0f }
    suspend fun setTextScale(scale: Float) = ds.edit { it[textScaleKey] = scale.coerceIn(0.85f, 1.3f) }

    val notifDm: Flow<Boolean> = ds.data.map { it[notifDmKey] ?: true }
    val notifGroup: Flow<Boolean> = ds.data.map { it[notifGroupKey] ?: true }
    val notifChannel: Flow<Boolean> = ds.data.map { it[notifChannelKey] ?: true }
    val notifShowText: Flow<Boolean> = ds.data.map { it[notifShowTextKey] ?: true }
    suspend fun setNotifDm(v: Boolean) = ds.edit { it[notifDmKey] = v }
    suspend fun setNotifGroup(v: Boolean) = ds.edit { it[notifGroupKey] = v }
    suspend fun setNotifChannel(v: Boolean) = ds.edit { it[notifChannelKey] = v }
    suspend fun setNotifShowText(v: Boolean) = ds.edit { it[notifShowTextKey] = v }

    // ---- #24: автоочистка кэша вложений ----

    /** Старше стольких дней удалять файлы кэша вложений; 0 — автоочистка выключена. */
    val mediaAutoCleanDays: Flow<Int> = ds.data.map { it[mediaAutoCleanDaysKey] ?: 0 }
    suspend fun setMediaAutoCleanDays(days: Int) = ds.edit { it[mediaAutoCleanDaysKey] = days.coerceAtLeast(0) }

    // ---- #24: автозагрузка медиа (Wi-Fi / мобильная сеть × фото/видео/файлы + лимит) ----

    private val adWifiKey = androidx.datastore.preferences.core.stringPreferencesKey("autodl_wifi")
    private val adMobileKey = androidx.datastore.preferences.core.stringPreferencesKey("autodl_mobile")
    private val adLimitKey = androidx.datastore.preferences.core.intPreferencesKey("autodl_limit_mb")

    val autoDownload: Flow<AutoDownloadConfig> = ds.data.map { prefs ->
        val def = AutoDownloadConfig.DEFAULT
        AutoDownloadConfig(
            wifi = prefs[adWifiKey]?.let { kindsOf(it) } ?: def.wifi,
            mobile = prefs[adMobileKey]?.let { kindsOf(it) } ?: def.mobile,
            limitMb = prefs[adLimitKey] ?: def.limitMb
        )
    }

    suspend fun setAutoDownload(config: AutoDownloadConfig) = ds.edit {
        it[adWifiKey] = config.wifi.joinToString(",") { k -> k.name }
        it[adMobileKey] = config.mobile.joinToString(",") { k -> k.name }
        it[adLimitKey] = config.limitMb.coerceAtLeast(0)
    }

    /** "PHOTO,VIDEO" → набор видов; мусор в ключе не должен ронять настройки. */
    private fun kindsOf(raw: String): Set<MediaKind> =
        raw.split(',').mapNotNull { name -> runCatching { MediaKind.valueOf(name) }.getOrNull() }.toSet()

    // ---- UnifiedPush (#11): push через дистрибьютора вместо вечного SSE-демона ----

    /** Пуш выключен по умолчанию: демон SSE остаётся страховкой. */
    val pushEnabled: Flow<Boolean> = ds.data.map { it[pushEnabledKey] ?: false }
    /** Id endpoint'а этой установки: генерится один раз и стабилен. */
    val pushEndpointId: Flow<String?> = ds.data.map { it[pushEndpointIdKey] }
    /** Package выбранного дистрибьютора. */
    val pushDistributor: Flow<String?> = ds.data.map { it[pushDistributorKey] }
    /** Полный URL endpoint'а, который выдал дистрибьютор (broadcast от REGISTER_RESULT). */
    val pushEndpointUrl: Flow<String?> = ds.data.map { it[pushEndpointUrlKey] }
    /** Id регистрации на сервере Spiritus (для удаления при logout/выключении). */
    val pushRegistrationId: Flow<String?> = ds.data.map { it[pushRegistrationIdKey] }

    suspend fun setPushEnabled(enabled: Boolean) = ds.edit { it[pushEnabledKey] = enabled }
    suspend fun setPushDistributor(pkg: String?) = ds.edit {
        if (pkg.isNullOrBlank()) it.remove(pushDistributorKey) else it[pushDistributorKey] = pkg
    }
    suspend fun setPushRegistrationId(id: String?) = ds.edit {
        if (id.isNullOrBlank()) it.remove(pushRegistrationIdKey) else it[pushRegistrationIdKey] = id
    }
    suspend fun savePushEndpoint(endpoint: String?) = ds.edit {
        if (endpoint.isNullOrBlank()) it.remove(pushEndpointUrlKey) else it[pushEndpointUrlKey] = endpoint
    }

    /** Id endpoint'а установки: генерится один раз (UUID), дальше стабилен. */
    suspend fun ensurePushEndpointId(): String {
        val existing = pushEndpointId.first()
        if (!existing.isNullOrBlank()) return existing
        val generated = java.util.UUID.randomUUID().toString()
        ds.edit { it[pushEndpointIdKey] = generated }
        return generated
    }

    /** При выключении пуша стираем endpoint/регистрацию/дистрибьютора (id установки можно переиспользовать). */
    suspend fun clearPush() = ds.edit {
        it.remove(pushEndpointUrlKey)
        it.remove(pushRegistrationIdKey)
        it.remove(pushDistributorKey)
    }

    private fun splitIds(raw: String?): List<String> =
        raw?.split('|')?.filter { it.isNotBlank() } ?: emptyList()

    val emojiRecents: Flow<List<String>> = ds.data.map { splitIds(it[emojiRecentsKey]) }
    suspend fun pushEmojiRecent(emoji: String) {
        val current = emojiRecents.first()
        val updated = (listOf(emoji) + current.filter { it != emoji }).take(24)
        ds.edit { it[emojiRecentsKey] = updated.joinToString("|") }
    }

    /** #458: выбранный оттенок кожи эмодзи (🏻..🏿); пусто — без оттенка. */
    val emojiTone: Flow<String> = ds.data.map { it[emojiToneKey].orEmpty() }
    suspend fun setEmojiTone(tone: String) = ds.edit { it[emojiToneKey] = tone }

    /** Недавние реакции (#77): новые первыми, для быстрой панели выбранного сообщения. */
    val reactionRecents: Flow<List<String>> = ds.data.map { splitIds(it[reactionRecentsKey]) }
    val reactionSet: Flow<List<String>> = ds.data.map { splitIds(it[reactionSetKey]) }
    suspend fun setReactionSet(emojis: List<String>) = ds.edit { it[reactionSetKey] = emojis.joinToString("|") }
    suspend fun pushReactionRecent(emoji: String) {
        val current = reactionRecents.first()
        val updated = (listOf(emoji) + current.filter { it != emoji }).take(24)
        ds.edit { it[reactionRecentsKey] = updated.joinToString("|") }
    }

    /** Sticker recents/favorites as "packId:stickerId" pairs joined by '|'. */
    val stickerRecents: Flow<List<String>> = ds.data.map { splitIds(it[stickerRecentsKey]) }
    val stickerFavorites: Flow<List<String>> = ds.data.map { splitIds(it[stickerFavoritesKey]) }
    suspend fun pushStickerRecent(pair: String) {
        val current = stickerRecents.first()
        val updated = (listOf(pair) + current.filter { it != pair }).take(24)
        ds.edit { it[stickerRecentsKey] = updated.joinToString("|") }
    }
    suspend fun toggleStickerFavorite(pair: String) {
        val current = stickerFavorites.first()
        val updated = if (pair in current) current - pair else listOf(pair) + current
        ds.edit { it[stickerFavoritesKey] = updated.joinToString("|") }
    }
}

/**
 * Secrets per server and account (access token, refresh cookie, cached user JSON),
 * encrypted with the Android Keystore before touching SharedPreferences.
 *
 * #492: ключи — `s_<serverId>_a_<accountId>_<what>`; старый формат `s_<serverId>_<what>`
 * читается как fallback и мигрирует в аккаунт при первом обращении с accountId
 * (userId из cachedUser; без профиля старая сессия сбрасывается, старые ключи удаляются).
 */
class SessionStore(context: Context) : SecretKeyStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("spiritus_secure", Context.MODE_PRIVATE)

    /** Ключ старого формата (до #492): сервер + слот. */
    private fun key(serverId: String, what: String) = "s_${serverId}_$what"

    /** Ключ #492: сервер + аккаунт + слот; accountId null — старый формат. */
    private fun key(serverId: String, accountId: String?, what: String) =
        if (accountId == null) key(serverId, what) else "s_${serverId}_a_${accountId}_$what"

    // ---------------- #492: миграция старой сессии ----------------

    private val legacySlots = setOf("access", "cookies", "user", "secret_priv")
    private val legacyPrefixes = listOf("secret_peer_", "secret_hello_", "secret_verified_", "secret_changed_")

    private fun isLegacySlot(rest: String): Boolean =
        rest in legacySlots || legacyPrefixes.any { rest.startsWith(it) }

    /** userId из accountId (`AccountConfig.idOf` = «serverId:userId»); null — не распознан. */
    private fun expectedUserId(accountId: String): String? =
        accountId.substringAfterLast(':', "").takeIf { it.isNotEmpty() }

    private fun parseUserId(userJson: String): String? = runCatching {
        Json.parseToJsonElement(userJson).jsonObject["id"]
            ?.let { (it as JsonPrimitive).content }
    }.getOrNull()

    /**
     * Перенос старых ключей `s_<serverId>_*` в аккаунт: с профилем (cachedUser) — копируем
     * все слоты в `s_<serverId>_a_<accountId>_*`; без профиля (или чужого userId) — сброс.
     * Старые ключи в обоих случаях удаляются. Вызывается под [lock] из чтения/записи токена.
     */
    private fun migrateLegacyLocked(serverId: String, accountId: String) {
        val all = prefs.all
        val legacyPrefix = "s_${serverId}_"
        val legacyKeys = all.keys.filter { k ->
            k.startsWith(legacyPrefix) && isLegacySlot(k.removePrefix(legacyPrefix))
        }
        if (legacyKeys.isEmpty()) return
        val newPrefix = key(serverId, accountId, "")
        val edit = prefs.edit()
        val userJson = prefs.getString(key(serverId, "user"), null)?.let { KeystoreCrypto.decrypt(it) }
        val userId = userJson?.let { parseUserId(it) }
        val expected = expectedUserId(accountId)
        if (userId.isNullOrBlank() || (expected != null && userId != expected)) {
            // Без профиля (или профиль чужого аккаунта) старую сессию не атрибутируем — сброс (#492).
            legacyKeys.forEach { edit.remove(it) }
        } else {
            legacyKeys.forEach { old ->
                val rest = old.removePrefix(legacyPrefix)
                when (val v = all[old]) {
                    // Значения в spiritus_secure уже зашифрованы KeystoreCrypto — копируем как есть.
                    is String -> edit.putString(newPrefix + rest, v)
                    is Boolean -> edit.putBoolean(newPrefix + rest, v)
                }
                edit.remove(old)
            }
        }
        edit.apply()
    }

    // ---------------- токен / куки / профиль ----------------

    @Synchronized
    fun accessToken(serverId: String, accountId: String? = null): String? {
        if (accountId == null) {
            return prefs.getString(key(serverId, "access"), null)?.let { KeystoreCrypto.decrypt(it) }
        }
        migrateLegacyLocked(serverId, accountId)
        return prefs.getString(key(serverId, accountId, "access"), null)?.let { KeystoreCrypto.decrypt(it) }
    }

    @Synchronized
    fun saveAccessToken(serverId: String, token: String?, accountId: String? = null) {
        if (accountId != null) migrateLegacyLocked(serverId, accountId)
        val k = key(serverId, accountId, "access")
        if (token.isNullOrBlank()) prefs.edit().remove(k).apply()
        else prefs.edit().putString(k, KeystoreCrypto.encrypt(token)).apply()
    }

    /** Serialized OkHttp cookies for this server+account (the httpOnly refresh cookie). */
    @Synchronized
    fun cookies(serverId: String, accountId: String? = null): String? {
        if (accountId != null) migrateLegacyLocked(serverId, accountId)
        return prefs.getString(key(serverId, accountId, "cookies"), null)?.let { KeystoreCrypto.decrypt(it) }
    }

    @Synchronized
    fun saveCookies(serverId: String, serialized: String?, accountId: String? = null) {
        val k = key(serverId, accountId, "cookies")
        if (serialized.isNullOrBlank()) prefs.edit().remove(k).apply()
        else prefs.edit().putString(k, KeystoreCrypto.encrypt(serialized)).apply()
    }

    @Synchronized
    fun cachedUser(serverId: String, accountId: String? = null): String? {
        if (accountId != null) migrateLegacyLocked(serverId, accountId)
        return prefs.getString(key(serverId, accountId, "user"), null)?.let { KeystoreCrypto.decrypt(it) }
    }

    @Synchronized
    fun saveCachedUser(serverId: String, json: String?, accountId: String? = null) {
        val k = key(serverId, accountId, "user")
        if (json.isNullOrBlank()) prefs.edit().remove(k).apply()
        else prefs.edit().putString(k, KeystoreCrypto.encrypt(json)).apply()
    }

    /**
     * Удалить сессию: [accountId] null — все ключи сервера (старый формат и все аккаунты,
     * удаление сервера); иначе — ключи одного аккаунта (#492).
     */
    @Synchronized
    fun clear(serverId: String, accountId: String? = null) {
        val prefix = "s_${serverId}_"
        val edit = prefs.edit()
        for ((k, _) in prefs.all) {
            if (!k.startsWith(prefix)) continue
            val rest = k.removePrefix(prefix)
            val mine = if (accountId == null) true else rest.startsWith("a_${accountId}_")
            if (mine && (isLegacySlot(rest) || rest.startsWith("a_"))) edit.remove(k)
        }
        edit.apply()
    }

    fun hasSession(serverId: String, accountId: String? = null): Boolean =
        !accessToken(serverId, accountId).isNullOrBlank()

    // --- SECRET (E2EE) key material, encrypted like the tokens above; #492 — по аккаунту ---
    @Synchronized
    override fun secretIdentityPriv(serverId: String, accountId: String?): String? {
        if (accountId != null) migrateLegacyLocked(serverId, accountId)
        return prefs.getString(key(serverId, accountId, "secret_priv"), null)?.let { KeystoreCrypto.decrypt(it) }
    }

    @Synchronized
    override fun saveSecretIdentityPriv(serverId: String, accountId: String?, b64: String?) {
        val k = key(serverId, accountId, "secret_priv")
        if (b64.isNullOrBlank()) prefs.edit().remove(k).apply()
        else prefs.edit().putString(k, KeystoreCrypto.encrypt(b64)).apply()
    }

    @Synchronized
    override fun secretPeerPub(serverId: String, accountId: String?, chatId: String): String? =
        prefs.getString(key(serverId, accountId, "secret_peer_$chatId"), null)?.let { KeystoreCrypto.decrypt(it) }

    @Synchronized
    override fun saveSecretPeerPub(serverId: String, accountId: String?, chatId: String, b64: String) {
        prefs.edit().putString(key(serverId, accountId, "secret_peer_$chatId"), KeystoreCrypto.encrypt(b64)).apply()
    }

    @Synchronized
    override fun secretHelloSent(serverId: String, accountId: String?, chatId: String): Boolean =
        prefs.getBoolean(key(serverId, accountId, "secret_hello_$chatId"), false)

    @Synchronized
    override fun markSecretHelloSent(serverId: String, accountId: String?, chatId: String) {
        prefs.edit().putBoolean(key(serverId, accountId, "secret_hello_$chatId"), true).apply()
    }

    @Synchronized
    override fun secretKeyVerified(serverId: String, accountId: String?, chatId: String): String? =
        prefs.getString(key(serverId, accountId, "secret_verified_$chatId"), null)

    @Synchronized
    override fun saveSecretKeyVerified(serverId: String, accountId: String?, chatId: String, hex: String?) {
        val k = key(serverId, accountId, "secret_verified_$chatId")
        if (hex == null) prefs.edit().remove(k).apply() else prefs.edit().putString(k, hex).apply()
    }

    @Synchronized
    override fun secretKeyChanged(serverId: String, accountId: String?, chatId: String): Boolean =
        prefs.getBoolean(key(serverId, accountId, "secret_changed_$chatId"), false)

    @Synchronized
    override fun saveSecretKeyChanged(serverId: String, accountId: String?, chatId: String, changed: Boolean) {
        prefs.edit().putBoolean(key(serverId, accountId, "secret_changed_$chatId"), changed).apply()
    }
}
