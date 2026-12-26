package com.chencohensolution.journal.update

/** Where an app update stands (Settings › App updates). */
sealed interface UpdateState {
    /** Not looked yet, or looked and this is the latest; [checkedAt] (epoch milliseconds) 0 before the first look. */
    data class Latest(val checkedAt: Long) : UpdateState
    data object Checking : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val percent: Int) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState

    /** "Install unknown apps" is off for Journal: Android's settings page opens, then Update again. */
    data class NeedsPermission(val release: AppRelease) : UpdateState

    /** [release] is what failed to install; null when looking for one failed. */
    data class Failed(val message: String, val release: AppRelease?) : UpdateState
}

/** What Android's installer answered for an update ([UpdateMachine.installed]). */
enum class InstallerStatus { NEEDS_USER, SUCCESS, ABORTED, FAILED }

/** How the installer's "the user must confirm" is asked ([UpdateMachine.installed]). */
enum class ConfirmBy {
    /** Nothing to confirm. */
    NONE,

    /** The user started it: the installer's own screen opens. */
    SCREEN,

    /** It ran with nobody looking: a notification opens the installer's screen. */
    NOTIFICATION,
}

/** The background update's next step ([UpdateMachine.unattended]). */
enum class UnattendedStep {
    /** Nothing to do: no newer release. */
    NOTHING,

    /**
     * Only the user can go on (automatic updates or "Install unknown apps" are off, or this version was refused when
     * Android asked): tell them, once per version.
     */
    NOTIFY_ONCE,

    /** Busy, or the app in use: try again later. */
    LATER,

    /** Download, look again whether the app is in use, and install. */
    DOWNLOAD,
}

/**
 * The app update's state machine, copied from the Talk app (push-to-talk-kmp, `update/UpdateMachine.kt`). Android
 * downloads, checks the file and installs (AppUpdates.kt); this says which state comes next.
 */
object UpdateMachine {
    /** A check, a download or an install is on: another waits. */
    fun busy(state: UpdateState): Boolean =
        state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing

    /** GitHub answered: the [offer], or this is the latest at [now]. */
    fun checked(offer: AppRelease?, now: Long): UpdateState =
        if (offer != null) UpdateState.Available(offer) else UpdateState.Latest(now)

    /** Looking failed: an offer shown before stays; else [message]. */
    fun checkFailed(before: UpdateState, message: String): UpdateState =
        before as? UpdateState.Available ?: UpdateState.Failed(message, null)

    /**
     * Whether coming to the screen looks for a release: not while [busy], and not within [CHECK_EVERY_MILLIS] of the
     * last look (GitHub answers 60 questions an hour per address).
     */
    fun lookNow(state: UpdateState, lastCheck: Long, now: Long): Boolean =
        !busy(state) && (now < lastCheck || now - lastCheck >= CHECK_EVERY_MILLIS)

    /** Update tapped, with [canInstall] ("Install unknown apps" on for Journal): download, else Android's settings first. */
    fun update(release: AppRelease, canInstall: Boolean): UpdateState =
        if (canInstall) UpdateState.Downloading(release, 0) else UpdateState.NeedsPermission(release)

    /**
     * The background work's next step for [offer]; [inUse]: the app on screen, backing up, freeing up space or casting.
     * [refused]: the version an install in the background last ended without installing. Play Protect may ask over
     * whatever is on the screen, so a version refused there isn't tried again by itself, only on a tap.
     */
    fun unattended(automatic: Boolean, offer: AppRelease?, refused: String?, canInstall: Boolean, busy: Boolean, inUse: Boolean): UnattendedStep = when {
        offer == null -> UnattendedStep.NOTHING
        !automatic || !canInstall || offer.version == refused -> UnattendedStep.NOTIFY_ONCE
        busy || inUse -> UnattendedStep.LATER
        else -> UnattendedStep.DOWNLOAD
    }

    /**
     * The installer's answer [status] for what [state] is installing ([unattended]: started by the background work):
     * the next state (null: unchanged) and how a confirmation is asked. An install the user cancelled offers the
     * release again; any other failure says [message].
     */
    fun installed(state: UpdateState, status: InstallerStatus, unattended: Boolean, message: String): Pair<UpdateState?, ConfirmBy> {
        val release = (state as? UpdateState.Installing)?.release
        return when (status) {
            InstallerStatus.NEEDS_USER ->
                if (unattended && release != null) UpdateState.Available(release) to ConfirmBy.NOTIFICATION else null to ConfirmBy.SCREEN
            InstallerStatus.SUCCESS -> null to ConfirmBy.NONE
            InstallerStatus.ABORTED ->
                (if (release != null) UpdateState.Available(release) else UpdateState.Failed(message, null)) to ConfirmBy.NONE
            InstallerStatus.FAILED -> UpdateState.Failed(message, release) to ConfirmBy.NONE
        }
    }

    const val CHECK_EVERY_MILLIS = 5 * 60_000L
}
