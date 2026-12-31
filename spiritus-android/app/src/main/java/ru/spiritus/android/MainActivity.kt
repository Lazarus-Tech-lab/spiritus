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
    /** #579: тема для [pendingChatId] (null — вся лента). */
    val pendingTopicId = MutableStateFlow<String?>(null)

    /** Контент из «Поделиться» другого приложения: ждёт выбора чата (SharePickerScreen). */
    val pendingShare = MutableStateFlow<SharePayload?>(null)

    /** #30: токен ссылки-приглашения (spiritus://join/<t> или клик по ссылке в сообщении): ждёт диалога превью. */
    val pendingJoinToken = MutableStateFlow<String?>(null)
    /** #692: ссылка на бота `spiritus://bot/<username>?start=`; открывается в главной фазе. */
    val pendingBotLink = MutableStateFlow<ru.spiritus.android.core.BotLink?>(null)

    /** #51: адрес сервера из ссылки spiritus://connect — ждёт формы «Сервер» (подставляется в поле). */
    val pendingServerUrl = MutableStateFlow<String?>(null)

    /** #469: окно сейчас в режиме «картинка в картинке» (App прячет оболочку, экран звонка — кнопки). */
    val inPip = MutableStateFlow(false)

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
        observePip()
    }

    private val calls get() = (application as SpiritusApp).container.calls

    /** #469: можно ли уйти в PiP — открыт экран живого звонка с видео, экран не заблокирован. */
    fun pipEligible(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        val st = calls.ui.value
        if (!calls.screenOnTop || !st.isLive || !st.hasVideo) return false
        return getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true
    }

    private fun pipParams(autoEnter: Boolean): android.app.PictureInPictureParams =
        android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 16)).apply {
            if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(autoEnter)
        }.build()

    /** «Назад» с экрана звонка с видео: уходим в PiP вместо закрытия экрана. */
    fun enterPip(): Boolean {
        if (!pipEligible()) return false
        return runCatching { enterPictureInPictureMode(pipParams(false)) }.getOrDefault(false)
    }

    private fun observePip() {
        if (Build.VERSION.SDK_INT < 26) return
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(calls.ui, calls.screenOnTopFlow) { st, top -> st to top }.collect { (st, _) ->
                runCatching { setPictureInPictureParams(pipParams(pipEligible())) }
                // Звонок закончился — PiP-окно закрываем (экран звонка закроется сам по IDLE).
                if (!st.isLive && inPip.value) moveTaskToBack(true)
            }
        }
    }

    // Android 8–11: «Домой» без autoEnter.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in 26..30) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        // Камера в PiP/свёрнутом виде не держится: собеседник видит «Камера на паузе».
        if (isInPictureInPictureMode) calls.pauseCamera() else calls.resumeCamera()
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
            // #579: тема задаётся до чата — App читает её при обработке pendingChatId.
            pendingTopicId.value = intent.getStringExtra(EXTRA_OPEN_TOPIC_ID)?.takeIf { it.isNotBlank() }
            pendingChatId.value = chatId
            // Одноразово: intent остаётся у Activity и вернётся при её пересоздании.
            intent.removeExtra(EXTRA_OPEN_CHAT_ID)
            intent.removeExtra(EXTRA_OPEN_TOPIC_ID)
        }
        if (intent?.getBooleanExtra(EXTRA_INSTALL_UPDATE, false) == true) {
            intent.removeExtra(EXTRA_INSTALL_UPDATE)
            ru.spiritus.android.data.AppUpdateWork.installReady(this)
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
            ru.spiritus.android.core.parseConnectUrl(intent.dataString)?.let {
                // #51: только подставляем адрес в форму «Сервер»; подключение — кнопкой, TOFU без изменений.
                pendingServerUrl.value = it
                setIntent(Intent(intent).setAction(Intent.ACTION_MAIN).setData(null))
                return
            }
            ru.spiritus.android.core.parseBotLink(intent.dataString)?.let {
                pendingBotLink.value = it
                setIntent(Intent(intent).setAction(Intent.ACTION_MAIN).setData(null))
                return
            }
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
        // #469: камеру возобновляем только если экран звонка на виду — иначе
        // (вернулись в чат) она снимала бы в фоне и занимала CameraX у кружков.
        if (!inPip.value && calls.screenVisible) calls.resumeCamera()
        // #48: возврат на передний план — страховка: экраны перечитают профиль/чаты/ленту.
        SseHub.foregroundTick.value += 1
    }

    override fun onStop() {
        // openChatId не сбрасываем: после возврата в приложение открыт тот же чат,
        // а подавление уведомлений и так завязано на appInForeground.
        SseHub.appInForeground = false
        calls.pauseCamera()
        super.onStop()
    }

    companion object {
        const val EXTRA_OPEN_CHAT_ID = "open_chat_id"
        /** #579: тема форума, которую открыть вместе с чатом. */
        const val EXTRA_OPEN_TOPIC_ID = "open_topic_id"
        const val EXTRA_OPEN_CALL = "open_call"
        const val EXTRA_CALL_ANSWER = "call_answer"
        /** #597: тап по «Обновление готово» — запустить установку скачанного APK. */
        const val EXTRA_INSTALL_UPDATE = "install_update"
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
