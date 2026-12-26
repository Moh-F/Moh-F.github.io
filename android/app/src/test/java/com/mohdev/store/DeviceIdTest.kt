package com.mohdev.store

import com.mohdev.store.core.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdTest {
    @Test fun hardwareFirstThenAndroid() {
        val both = DeviceId.choose("abcd", "1234")
        val onlyAndroid = DeviceId.choose(null, "1234")
        assertTrue(both.first!!.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals(both.first, both.second)
        assertEquals("the same device is still found when Widevine is gone", both.second, onlyAndroid.first)
        assertNull(onlyAndroid.second)
        assertNull(DeviceId.choose(null, null).first)
    }

    /** Must never change: a different hash would be a different device for the dashboard. */
    @Test fun theHashIsFixed() =
        assertEquals("276270a3bc1d5069c31e469998d388b2678ca51580db6428d04b8b34f7016cf6", DeviceId.hash("wv:00ff"))

    @Test fun onlyRealCodesAreKept() {
        assertTrue(DeviceId.validCode("FS-3B9C-2D7E"))
        assertFalse(DeviceId.validCode("null"))
        assertFalse(DeviceId.validCode(""))
    }
}
