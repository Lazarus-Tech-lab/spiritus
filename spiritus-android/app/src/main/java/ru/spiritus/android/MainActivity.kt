package ru.spiritus.android

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.App
import ru.spiritus.android.ui.ShareIntents
import ru.spiritus.android.ui.SharePayload
import java.util.Locale

class MainActivity : ComponentActivity() {

    /** Chat to open when launched from a system notification. */
    val pendingChatId = MutableStateFlow<String?>(null)

    /** Контент из «Поделиться» другого приложения: ждёт выбора чата (SharePickerScreen). */
    val pendingShare = MutableStateFlow<SharePayload?>(null)

    /** #30: токен ссылки-приглашения (spiritus://join/<t> или клик по ссылке в сообщении): ждёт диалога превью. */
    val pendingJoinToken = MutableStateFlow<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        // Mirror of the language preference (SharedPreferences) so the locale
        // can be applied synchronously before the first composition.
        val lang = newBase.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
            .getString("language", "system")
        val locale = when (lang) {
            "ru" -> Locale("ru")
            "en" -> Locale("en")
            else -> Locale.getDefault()
        }
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // #249: пересоздание (смена языка, тема) восстанавливает стек само — старый intent
        // не перечитываем, иначе open_chat_id из давнего уведомления снова открывает чат.
        // Запуск из «Недавних» несёт исходный intent — его тоже не повторяем.
        val fromHistory = intent?.flags?.and(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !fromHistory) handleIntent(intent)
        app = App(this, savedInstanceState)
        observeCallLockScreen()
    }

    /**
     * #468: поверх блокировки и с включением экрана — только пока звонок live (на IDLE/ENDED флаги снимаем,
     * иначе приложение осталось бы доступным поверх блокировки). Закрыли экран звонка под блокировкой —
     * просим систему разблокировать, а не показываем чаты поверх неё.
     */
    private fun observeCallLockScreen() {
        val calls = (application as SpiritusApp).container.calls
        lifecycleScope.launch {
            var wasOpen = false
            var closedInCall = false
            var keep = false
            kotlinx.coroutines.flow.combine(calls.ui, calls.screenOpenFlow) { st, open -> st to open }.collect { (st, open) ->
                if (!st.isLive) closedInCall = false
                if (wasOpen && !open && st.isLive) closedInCall = true
                wasOpen = open
                val want = ru.spiritus.android.core.call.CallNotifyLogic.keepOverLockscreen(st.phase, open, closedInCall)
                if (Build.VERSION.SDK_INT >= 27) {
                    setShowWhenLocked(want)
                    setTurnScreenOn(want)
                }
                // Ушли с экрана звонка под блокировкой — флаги сняты, просим разблокировать.
                if (keep && !want && st.isLive) {
                    val km = getSystemService(KeyguardManager::class.java)
                    if (km?.isKeyguardLocked == true) km.requestDismissKeyguard(this@MainActivity, null)
                }
                keep = want
            }
        }
    }

    /** Корень UI на View (#253). */
    private lateinit var app: App

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::app.isInitialized) app.saveState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::app.isInitialized) app.onConfigurationChanged(newConfig)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val chatId = intent?.getStringExtra(EXTRA_OPEN_CHAT_ID)
        if (!chatId.isNullOrBlank()) {
            pendingChatId.value = chatId
            // Одноразово: intent остаётся у Activity и вернётся при её пересоздании.
            intent.removeExtra(EXTRA_OPEN_CHAT_ID)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_CALL, false) == true) {
            // #467: нажатие на уведомление звонка — вернуться на экран звонка (App откроет Dest.Call).
            (application as SpiritusApp).container.calls.openScreenRequested.value = true
            intent.removeExtra(EXTRA_OPEN_CALL)
            // #468: «Ответить» из уведомления — экран звонка примет вызов (запросив микрофон).
            if (intent.getBooleanExtra(EXTRA_CALL_ANSWER, false)) {
                (application as SpiritusApp).container.calls.requestAnswer(intent.getStringExtra(EXTRA_CALL_ID))
                intent.removeExtra(EXTRA_CALL_ANSWER)
                intent.removeExtra(EXTRA_CALL_ID)
            }
        }
        if (intent?.action == Intent.ACTION_VIEW) {
            val token = ru.spiritus.android.core.parseInviteToken(intent.dataString)
            if (token != null) {
                pendingJoinToken.value = token
                // Одноразово: иначе повторится при пересоздании Activity.
                setIntent(Intent(intent).setAction(Intent.ACTION_MAIN).setData(null))
            }
        }
        if (intent != null && ShareIntents.isShare(intent)) {
            // Право на чтение чужих Uri временное — копируем в кэш сразу, вне главного потока.
            lifecycleScope.launch {
                val payload = withContext(Dispatchers.IO) { runCatching { ShareIntents.parse(this@MainActivity, intent) }.getOrNull() }
                if (payload != null) pendingShare.value = payload
            }
            // Повторный onCreate (поворот) не должен снова делиться тем же.
            setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
        }
    }

    override fun onStart() {
        super.onStart()
        SseHub.appInForeground = true
        // #48: возврат на передний план — страховка: экраны перечитают профиль/чаты/ленту.
        SseHub.foregroundTick.value += 1
    }

    override fun onStop() {
        // openChatId не сбрасываем: после возврата в приложение открыт тот же чат,
        // а подавление уведомлений и так завязано на appInForeground.
        SseHub.appInForeground = false
        super.onStop()
    }

    companion object {
        const val EXTRA_OPEN_CHAT_ID = "open_chat_id"
        const val EXTRA_OPEN_CALL = "open_call"
        const val EXTRA_CALL_ANSWER = "call_answer"
        /** #533: id звонка, к которому относится «Ответить». */
        const val EXTRA_CALL_ID = "call_id"

        fun openChatIntent(context: Context, chatId: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_OPEN_CHAT_ID, chatId)
            }

        fun bundleOf(chatId: String) = bundleOf(EXTRA_OPEN_CHAT_ID to chatId)
    }
}
