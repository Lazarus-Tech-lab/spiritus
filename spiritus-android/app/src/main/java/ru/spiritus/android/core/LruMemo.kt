package ru.spiritus.android.core

/**
 * Небольшой LRU-кэш вычислений (#206): например, расшифрованные тела SECRET-сообщений
 * по (id, nonce), чтобы лента не расшифровывала все сообщения на каждое изменение.
 * Не потокобезопасен — используется из главного потока (Compose).
 */
class LruMemo<K, V>(private val maxSize: Int) {
    private val map = object : LinkedHashMap<K, Any?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Any?>?): Boolean = size > maxSize
    }

    @Suppress("UNCHECKED_CAST")
    fun getOrPut(key: K, compute: () -> V): V {
        if (map.containsKey(key)) return map[key] as V
        val value = compute()
        map[key] = value
        return value
    }

    fun clear() = map.clear()

    val size: Int get() = map.size
}
