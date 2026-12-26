package com.chencohensolution.journal.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateMachineTest {
    private val release = AppRelease("2026.12.26.2", "https://example.com/a.apk", 1, "ab".repeat(32))

    @Test
    fun theBackgroundInstallsOnlyWhenNothingIsGoingOn() {
        fun step(automatic: Boolean = true, offer: AppRelease? = release, refused: String? = null, canInstall: Boolean = true, busy: Boolean = false, inUse: Boolean = false) =
            UpdateMachine.unattended(automatic, offer, refused, canInstall, busy, inUse)
        assertEquals(UnattendedStep.DOWNLOAD, step())
        assertEquals(UnattendedStep.LATER, step(inUse = true))
        assertEquals(UnattendedStep.LATER, step(busy = true))
        assertEquals(UnattendedStep.NOTIFY_ONCE, step(automatic = false))
        assertEquals(UnattendedStep.NOTIFY_ONCE, step(canInstall = false))
        assertEquals(UnattendedStep.NOTIFY_ONCE, step(refused = release.version))
        assertEquals(UnattendedStep.DOWNLOAD, step(refused = "2026.12.26"))
        assertEquals(UnattendedStep.NOTHING, step(offer = null, automatic = false))
    }

    @Test
    fun comingToTheScreenLooksAtMostEveryFiveMinutes() {
        val latest = UpdateState.Latest(0)
        assertTrue(UpdateMachine.lookNow(latest, 0, 1_000_000))
        assertFalse(UpdateMachine.lookNow(latest, 900_000, 1_000_000))
        assertTrue(UpdateMachine.lookNow(latest, 2_000_000, 1_000_000)) // the clock was set back
        assertFalse(UpdateMachine.lookNow(UpdateState.Checking, 0, 1_000_000))
    }

    @Test
    fun aFailedLookKeepsAnOffer() {
        assertEquals(UpdateState.Available(release), UpdateMachine.checkFailed(UpdateState.Available(release), "x"))
        assertEquals(UpdateState.Failed("x", null), UpdateMachine.checkFailed(UpdateState.Latest(5), "x"))
    }

    @Test
    fun theInstallersAnswers() {
        val installing = UpdateState.Installing(release)
        assertEquals(null to ConfirmBy.SCREEN, UpdateMachine.installed(installing, InstallerStatus.NEEDS_USER, false, "x"))
        assertEquals(UpdateState.Available(release) to ConfirmBy.NOTIFICATION, UpdateMachine.installed(installing, InstallerStatus.NEEDS_USER, true, "x"))
        assertEquals(UpdateState.Available(release) to ConfirmBy.NONE, UpdateMachine.installed(installing, InstallerStatus.ABORTED, false, "x"))
        assertEquals(UpdateState.Failed("x", release) to ConfirmBy.NONE, UpdateMachine.installed(installing, InstallerStatus.FAILED, true, "x"))
        assertEquals(null to ConfirmBy.NONE, UpdateMachine.installed(installing, InstallerStatus.SUCCESS, true, "x"))
    }

    @Test
    fun updateNeedsAndroidsPermissionFirst() {
        assertEquals(UpdateState.NeedsPermission(release), UpdateMachine.update(release, false))
        assertEquals(UpdateState.Downloading(release, 0), UpdateMachine.update(release, true))
    }
}
