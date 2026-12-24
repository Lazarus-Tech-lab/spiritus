package ru.spiritus.android.core

/** #533: держатели in-app SSE-потока (без демона). */
enum class SseHolder { UI, CALL }

object InAppSseLogic {
    /** Поток нужен, если вошли, демон выключен и есть хотя бы один держатель. */
    fun shouldRun(holders: Set<SseHolder>, daemonOn: Boolean, loggedIn: Boolean): Boolean =
        loggedIn && !daemonOn && holders.isNotEmpty()
}
