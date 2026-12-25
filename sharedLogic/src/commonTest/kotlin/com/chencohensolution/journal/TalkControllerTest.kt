package com.chencohensolution.journal

import com.chencohensolution.journal.talk.TalkApi
import com.chencohensolution.journal.talk.TalkController
import com.chencohensolution.journal.talk.TalkInvite
import com.chencohensolution.journal.talk.TalkLink
import com.chencohensolution.journal.talk.TalkUnsupported
import com.chencohensolution.journal.talk.isTalkLink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeTalkApi : TalkApi {
    var link: TalkLink? = null
    var asked = 0
    var invites = 0
    var error: Exception? = null

    override suspend fun link(): TalkLink? {
        asked++
        error?.let { throw it }
        return link
    }

    override suspend fun invite(): TalkInvite {
        error?.let { throw it }
        invites++
        return TalkInvite("ptt://journal?code=AB$invites", "AB$invites", 600_000)
    }

    override suspend fun disconnect(): Boolean {
        error?.let { throw it }
        return (link != null).also { link = null }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TalkControllerTest {
    private val api = FakeTalkApi()
    private fun TestScope.controller() = TalkController(api, StandardTestDispatcher(testScheduler), now = { testScheduler.currentTime })

    @Test
    fun allowingGivesTheLinkAndTheInviteGoesOnceTalkConnected() = runTest {
        val talk = controller()
        val watch = talk.watch()
        runCurrent()
        assertTrue(talk.currentState.loaded)
        assertNull(talk.currentState.link)

        var opened: String? = null
        talk.allow { opened = it }
        assertTrue(talk.currentState.acting)
        talk.allow { error("one at a time") }
        runCurrent()
        assertEquals("ptt://journal?code=AB1", opened)
        assertEquals(opened, talk.currentState.invite?.link)
        assertFalse(talk.currentState.acting)

        api.link = TalkLink("hen", 5, 0, null)
        advanceTimeBy(3_001)
        assertNull(talk.currentState.invite)
        assertEquals("hen", talk.currentState.link?.name)

        val asked = api.asked
        advanceTimeBy(29_000)
        assertEquals(asked, api.asked, "connected: asked every 30 s only")
        watch.cancel()
        talk.close()
    }

    @Test
    fun connectingAgainKeepsTheInviteUntilTheNewOneIsThere() = runTest {
        api.link = TalkLink("hen", 5, 40, 9)
        val talk = controller()
        val watch = talk.watch()
        runCurrent()
        talk.allow {}
        advanceTimeBy(3_001)
        assertNotNull(talk.currentState.invite, "still the account of before")
        api.link = TalkLink("hen", 8_000, 0, null)
        advanceTimeBy(3_001)
        assertNull(talk.currentState.invite)
        watch.cancel()
        talk.close()
    }

    @Test
    fun disconnectingForgetsTheAccountAndAFailureKeepsIt() = runTest {
        api.link = TalkLink("hen", 5, 40, 9)
        val talk = controller()
        talk.refresh()
        runCurrent()
        api.error = IllegalStateException("offline")
        talk.disconnect()
        runCurrent()
        assertEquals("offline", talk.currentState.error)
        assertNotNull(talk.currentState.link)
        api.error = null
        talk.disconnect()
        runCurrent()
        assertNull(talk.currentState.link)
        assertNull(talk.currentState.error)
        talk.close()
    }

    @Test
    fun anOlderServerSaysSo() = runTest {
        api.error = TalkUnsupported()
        val talk = controller()
        talk.refresh()
        runCurrent()
        assertTrue(talk.currentState.unsupported)
        assertNull(talk.currentState.error)
        talk.close()
    }

    @Test
    fun onlyTalksOwnLinkAsks() {
        assertTrue(isTalkLink("journal://talk"))
        assertTrue(isTalkLink("journal://talk/"))
        assertFalse(isTalkLink("journal://talkative"))
        assertFalse(isTalkLink("journal://swap?code=1"))
    }
}
