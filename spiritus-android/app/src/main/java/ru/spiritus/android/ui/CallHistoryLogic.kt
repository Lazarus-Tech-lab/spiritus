package ru.spiritus.android.ui

import ru.spiritus.android.data.CallResponse

/** #471: вид строки истории звонков. */
enum class CallKind { INCOMING, OUTGOING, MISSED }

/**
 * Входящий без разговора (не принят: MISSED/DECLINED/CANCELLED/BUSY/FAILED без ответа) — «пропущенный» (красный);
 * остальные — по направлению. Исходящий, на который не ответили, остаётся исходящим, как в Telegram.
 */
fun callKind(c: CallResponse): CallKind {
    if (c.direction != "IN") return CallKind.OUTGOING
    val answered = c.answeredAt != null || c.durationSec > 0 || c.reason == "COMPLETED"
    return if (answered) CallKind.INCOMING else CallKind.MISSED
}

/** Длительность: «0:07», «3:25», «1:02:03». */
fun formatCallDuration(sec: Long): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}

/** Склейка страниц: повторы по id отбрасываются, порядок сохраняется. */
fun mergeCallPages(old: List<CallResponse>, next: List<CallResponse>): List<CallResponse> {
    val seen = old.mapTo(HashSet()) { it.id }
    return old + next.filter { seen.add(it.id) }
}

/**
 * #525: нужно ли догрузить следующую страницу — есть курсор, нет загрузки/ошибки и содержимое не заполняет экран
 * (с запасом [thresholdPx] до низа) либо пользователь у низа.
 */
fun shouldLoadMoreCalls(hasCursor: Boolean, loading: Boolean, hasError: Boolean, scrollY: Int, viewH: Int, contentH: Int, thresholdPx: Int): Boolean =
    hasCursor && !loading && !hasError && viewH > 0 && scrollY + viewH >= contentH - thresholdPx

/** Допустимые значения «Кто может мне звонить»; неизвестное → по умолчанию CONTACTS. */
val CALLS_PRIVACY_MODES: List<String> = listOf("EVERYONE", "CONTACTS", "NOBODY")

fun normalizeCallsPrivacy(mode: String?): String = if (mode != null && mode in CALLS_PRIVACY_MODES) mode else "CONTACTS"
