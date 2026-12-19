package com.semicalm.tarayicim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdBlockerParseTest {
    @Test
    fun hostsBicimi() {
        assertEquals("ads.example.com", AdBlocker.parseLine("0.0.0.0 ads.example.com"))
        assertEquals("ads.example.com", AdBlocker.parseLine("127.0.0.1\tADS.example.com # yorum"))
    }

    @Test
    fun adblockBicimi() {
        assertEquals("tracker.net", AdBlocker.parseLine("||tracker.net^"))
        assertEquals("tracker.net", AdBlocker.parseLine("||tracker.net^\$third-party"))
        assertNull(AdBlocker.parseLine("||tracker.net^\$script,domain=a.com"))
        assertNull(AdBlocker.parseLine("##.reklam"))
    }

    @Test
    fun duzListeVeYoksayilanlar() {
        assertEquals("reklam.com.tr", AdBlocker.parseLine("reklam.com.tr"))
        assertNull(AdBlocker.parseLine("# yorum"))
        assertNull(AdBlocker.parseLine("! yorum"))
        assertNull(AdBlocker.parseLine("127.0.0.1 localhost"))
        assertNull(AdBlocker.parseLine("0.0.0.0 0.0.0.0"))
        assertNull(AdBlocker.parseLine("tekkelime"))
        assertNull(AdBlocker.parseLine(""))
    }
}
