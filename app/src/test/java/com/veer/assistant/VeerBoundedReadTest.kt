package com.veer.assistant

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class VeerBoundedReadTest {
    @Test fun readsContentUpToTheLimit() {
        val data = ByteArray(20_000) { (it % 100).toByte() }
        assertArrayEquals(data, readAtMost(ByteArrayInputStream(data), data.size))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsContentOverTheLimit() {
        readAtMost(ByteArrayInputStream(ByteArray(20_001)), 20_000)
    }
}
