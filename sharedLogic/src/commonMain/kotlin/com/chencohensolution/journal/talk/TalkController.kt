package com.chencohensolution.journal.talk

import com.chencohensolution.journal.connection.ObservationHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

// Settings › Backup › Talk (docs/screens/talk.md; journal-server-go docs/talk.md): the user's Talk account kept in their
// journal. The user says yes here, which makes an invite (a link for the Talk app on this phone, or a QR code for Talk on
// another; 10 minutes, once); the user's Talk server then delivers their chats' files to the journal server by itself.

/** The link Talk opens to ask for its backup here: `journal://talk`, with nothing in it. */
fun isTalkLink(text: String): Boolean {
    val link = text.trim().lowercase()
    return TALK_LINK.let { link == it || link.startsWith("$it/") || link.startsWith("$it?") }
}

private const val TALK_LINK = "journal://talk"

/** The connected Talk account. */
data class TalkLink(
    /** As its server names it. */
    val name: String,
    val addedAtMillis: Long,
    /** Files here that were in Talk messages, the user's own photos among them. */
    val files: Int,
    /** When the last came; null before the first. */
    val lastAddedAtMillis: Long?,
)

/** An invite made for Talk: its [link] opens Talk, or shows as a QR code. */
data class TalkInvite(val link: String, val code: String, val expiresAtMillis: Long) {
    fun secondsLeft(nowMillis: Long): Int = ((expiresAtMillis - nowMillis) / 1000).coerceAtLeast(0).toInt()
    fun expired(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis
}

data class TalkState(
    /** The connected account; null when none is (or before [loaded]). */
    val link: TalkLink? = null,
    /** The server answered at least once. */
    val loaded: Boolean = false,
    /** The server can't keep a Talk account: it is older than this. */
    val unsupported: Boolean = false,
    /** The invite Talk hasn't used yet, until [TalkController.closeInvite] or Talk connected. */
    val invite: TalkInvite? = null,
    /** A call is out: the buttons wait. */
    val acting: Boolean = false,
    /** The last call failed (the server can't be reached, or answered an error). */
    val error: String? = null,
) {
    companion object {
        /** Before the server answered; for Swift, which has no default arguments. */
        val NONE = TalkState()
    }
}

/** The server doesn't know Talk (it is from before it). */
internal class TalkUnsupported : Exception("The server can't keep a Talk account")

/** The Talk calls (Talk.graphql); [HttpTalkApi] over the server, a fake in tests. Each throws [TalkUnsupported] on an older server. */
internal interface TalkApi {
    /** Null when no account is connected. */
    suspend fun link(): TalkLink?
    suspend fun invite(): TalkInvite
    suspend fun disconnect(): Boolean
}

/**
 * The user's Talk account, for Settings › Backup › Talk. [refresh] asks once; while the page shows, [watch] asks every
 * [inviteEveryMillis] while an invite waits for Talk, every [idleEveryMillis] otherwise.
 */
@OptIn(ExperimentalTime::class)
class TalkController internal constructor(
    private val api: TalkApi,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val inviteEveryMillis: Long = 3_000,
    private val idleEveryMillis: Long = 30_000,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val _state = MutableStateFlow(TalkState())
    val state: StateFlow<TalkState> = _state.asStateFlow()

    /** Same as `state.value`, typed for Swift. */
    val currentState: TalkState get() = _state.value

    /** The clock the countdown uses, for the apps. */
    fun nowMillis(): Long = now()

    /** Asks the server once whether an account is connected. */
    fun refresh() {
        scope.launch { ask() }
    }

    /** Asks until the handle is cancelled: while the Talk page shows. */
    fun watch(): ObservationHandle {
        val job = scope.launch {
            while (true) {
                ask()
                val invite = _state.value.invite
                val quick = invite != null && !invite.expired(now())
                withTimeoutOrNull(if (quick) inviteEveryMillis else idleEveryMillis) { wake.receive() }
            }
        }
        return ObservationHandle { job.cancel() }
    }

    /**
     * The user said yes: makes the invite, which Talk's server takes. [onReady] gets its link, to open Talk on this
     * phone; without one the page shows it as a QR code.
     */
    fun allow(onReady: (String) -> Unit) = act {
        val invite = api.invite()
        _state.update { it.copy(invite = invite) }
        onReady(invite.link)
    }

    /** Closes the invite (its code still works until it expires). */
    fun closeInvite() {
        _state.update { it.copy(invite = null) }
    }

    /** Takes nothing more from Talk; what it delivered stays. */
    fun disconnect() = act {
        api.disconnect()
        _state.update { it.copy(link = null, invite = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun act(block: suspend () -> Unit) {
        if (_state.value.acting) return
        _state.update { it.copy(acting = true, error = null) }
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
            _state.update { it.copy(acting = false) }
            wake.trySend(Unit)
        }
    }

    private suspend fun ask() {
        try {
            val link = api.link()
            _state.update { s ->
                // A new account since the invite was made (or the same one connected again): Talk used it.
                val used = s.loaded && link != null && link.addedAtMillis != s.link?.addedAtMillis
                s.copy(link = link, loaded = true, unsupported = false, invite = s.invite.takeUnless { used }, error = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    private fun failed(e: Exception) = _state.update {
        if (e is TalkUnsupported) it.copy(unsupported = true, loaded = true) else it.copy(error = e.message ?: "The server can't be reached")
    }

    fun observe(onChange: (TalkState) -> Unit): ObservationHandle {
        val job = scope.launch { state.collect(onChange) }
        return ObservationHandle { job.cancel() }
    }

    fun close() = scope.cancel()
}
