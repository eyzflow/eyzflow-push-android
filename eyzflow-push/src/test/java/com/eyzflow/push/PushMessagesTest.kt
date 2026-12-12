package com.eyzflow.push

import com.eyzflow.push.PushMessages.LinkKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushMessagesTest {
    @Test
    fun backgroundTapExtrasFromTheSystem() {
        val extras = mapOf<String, Any?>(
            "campaign_id" to "c-1",
            "link" to "https://www.example.com/title/1",
            "google.message_id" to "0:123",
            "google.sent_time" to 1L,
            "from" to "1234",
            "collapse_key" to "com.example",
        )
        val open = PushMessages.openOf(extras)!!
        assertEquals("c-1", open.campaignId)
        assertEquals("https://www.example.com/title/1", open.link)
        assertEquals(mapOf("campaign_id" to "c-1", "link" to "https://www.example.com/title/1"), open.data)
    }

    @Test
    fun libraryTapWithEmptyLink() {
        val open = PushMessages.openOf(
            mapOf(PushMessages.EXTRA_FROM_EYZFLOW to true, "campaign_id" to "c-2", "link" to ""),
        )!!
        assertEquals("c-2", open.campaignId)
        assertNull(open.link)
    }

    @Test
    fun ordinaryLaunchIsNotATap() {
        assertNull(PushMessages.openOf(emptyMap()))
        assertNull(PushMessages.openOf(mapOf("from" to "1234", "other" to "x")))
    }

    @Test
    fun handledIntentIsNotHandledAgain() {
        assertNull(PushMessages.openOf(mapOf("campaign_id" to "c-1", PushMessages.EXTRA_HANDLED to true)))
    }

    @Test
    fun linkKinds() {
        assertEquals(LinkKind.WEB, PushMessages.linkKind("https://www.example.com"))
        assertEquals(LinkKind.WEB, PushMessages.linkKind(" HTTPS://example.com "))
        assertEquals(LinkKind.APP, PushMessages.linkKind("myapp://title/1"))
        assertEquals(LinkKind.NONE, PushMessages.linkKind(""))
        assertEquals(LinkKind.NONE, PushMessages.linkKind(null))
        assertEquals(LinkKind.NONE, PushMessages.linkKind("/relative/path"))
        assertEquals(LinkKind.NONE, PushMessages.linkKind("javascript:alert(1)"))
        assertEquals(LinkKind.NONE, PushMessages.linkKind("file:///sdcard/x"))
        assertEquals(LinkKind.NONE, PushMessages.linkKind("intent://x#Intent;end"))
    }

    @Test
    fun readCappedStopsAtTheLimit() {
        val small = ByteArray(100) { it.toByte() }
        assertArrayEquals(small, PushMessages.readCapped(small.inputStream(), 100))
        assertNull(PushMessages.readCapped(ByteArray(101).inputStream(), 100))
    }

    @Test
    fun sampleSizeHalvesWhileLargeEnough() {
        assertEquals(1, PushMessages.sampleSize(1000, 500, 1440))
        assertEquals(2, PushMessages.sampleSize(3000, 2000, 1440))
        assertEquals(4, PushMessages.sampleSize(6000, 4000, 1440))
    }
}
