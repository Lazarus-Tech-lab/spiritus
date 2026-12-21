package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LruMemoTest {
    @Test fun computesOnce() {
        val memo = LruMemo<String, Int>(10)
        var calls = 0
        repeat(3) { assertEquals(42, memo.getOrPut("a") { calls++; 42 }) }
        assertEquals(1, calls)
    }

    @Test fun cachesNullResults() {
        val memo = LruMemo<String, String?>(10)
        var calls = 0
        repeat(2) { assertNull(memo.getOrPut("x") { calls++; null }) }
        assertEquals(1, calls)
    }

    @Test fun evictsLeastRecentlyUsed() {
        val memo = LruMemo<Int, Int>(2)
        memo.getOrPut(1) { 1 }
        memo.getOrPut(2) { 2 }
        memo.getOrPut(1) { 1 } // 1 теперь свежий
        memo.getOrPut(3) { 3 } // вытесняет 2
        var recomputed = false
        memo.getOrPut(2) { recomputed = true; 2 }
        assertEquals(true, recomputed)
        assertEquals(2, memo.size)
    }
}
