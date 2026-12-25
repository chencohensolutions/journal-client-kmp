package com.chencohensolution.journal.ui.library

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohensolution.journal.R
import com.chencohensolution.journal.talk.TalkController
import com.chencohensolution.journal.talk.TalkInvite
import com.chencohensolution.journal.talk.TalkLink
import com.chencohensolution.journal.talk.TalkState
import kotlinx.coroutines.delay
import java.text.NumberFormat

// Settings › Backup › Talk (docs/screens/talk.md): the user's Talk account kept in their journal. Talk opens it with
// journal://talk; the yes here makes the link that opens Talk again, or that Talk on another phone scans.

/** Talk's Android app: its links open only there, so no other app can take the code. */
private const val TALK_PACKAGE = "com.chencohen.ptt"

internal class TalkActions(
    /** The user said yes: makes the link and opens Talk with it. */
    val allow: () -> Unit = {},
    val openTalk: (TalkInvite) -> Unit = {},
    val closeInvite: () -> Unit = {},
    val disconnect: () -> Unit = {},
)

/** [asked]: Talk opened the app for this, and the question shows at once. */
@Composable
internal fun TalkRoute(asked: Boolean, talk: TalkController, pop: () -> Unit) {
    val state by talk.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val watch = talk.watch()
        onDispose { watch.cancel() }
    }
    var now by remember { mutableLongStateOf(talk.nowMillis()) }
    LaunchedEffect(state.invite != null) {
        while (state.invite != null) {
            now = talk.nowMillis()
            delay(1_000)
        }
    }
    val noApp = stringResource(R.string.talk_no_app)
    val open: (String) -> Unit = { if (!openTalk(context, it)) AppMessages.post(noApp) }
    val lockTitle = stringResource(R.string.talk_ask_title)
    // Whoever connects can fill the journal from their account: the phone's own lock first, where it has one.
    val allow = {
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true) {
            askForPhoneLock(context, lockTitle) { talk.allow(open) }
        } else {
            talk.allow(open)
        }
    }
    val back = { talk.closeInvite(); pop() }
    TalkScreen(
        state, now, asked,
        TalkActions(allow = { allow() }, openTalk = { open(it.link) }, closeInvite = talk::closeInvite, disconnect = talk::disconnect),
        back,
    )
}

/** Opens Talk on this phone with the invite's [link]; false when it isn't here. */
private fun openTalk(context: Context, link: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(TALK_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/**
 * Settings › Backup › Talk: what is kept; then the button that lets Talk in, the invite waiting for Talk (a QR code for
 * Talk on another phone), or the connected account with its files and Disconnect.
 */
@Composable
internal fun TalkScreen(state: TalkState, nowMillis: Long, asked: Boolean, actions: TalkActions, back: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(asked) }
    var disconnecting by remember { mutableStateOf(false) }
    val link = state.link
    val invite = state.invite
    SettingsScaffold(stringResource(R.string.talk_title), back, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageNote(stringResource(R.string.talk_body))
        if (state.unsupported) {
            PageNote(stringResource(R.string.talk_unsupported))
            return@SettingsScaffold
        }
        if (link != null) LinkCard(link, state.acting, reconnect = { asking = true }, disconnect = { disconnecting = true })
        when {
            invite != null -> InviteCard(invite, nowMillis, state.acting, { actions.openTalk(invite) }, actions.allow)
            link == null && state.loaded -> Box(Modifier.padding(horizontal = 16.dp)) {
                PrimaryButton(stringResource(R.string.talk_allow), { asking = true }, enabled = !state.acting, busy = state.acting)
            }
        }
        if (state.error != null) PageNote(stringResource(R.string.talk_offline))
    }
    // Asked once the server answered: one that can't keep Talk says so instead, and a connected account is named.
    if (asking && state.loaded && !state.unsupported) {
        val body = stringResource(R.string.talk_ask_body)
        ConfirmSheet(
            title = stringResource(R.string.talk_ask_title),
            body = if (link == null) body else body + "\n\n" + stringResource(R.string.talk_ask_replace, link.name),
            confirmLabel = stringResource(R.string.talk_allow),
            destructive = false,
            onConfirm = { asking = false; actions.allow() },
            onDismiss = { asking = false },
            cancelLabel = stringResource(R.string.talk_not_now),
        )
    }
    if (disconnecting) {
        ConfirmSheet(
            title = stringResource(R.string.talk_disconnect_title),
            body = stringResource(R.string.talk_disconnect_body),
            confirmLabel = stringResource(R.string.talk_disconnect),
            destructive = true,
            onConfirm = { disconnecting = false; actions.disconnect() },
            onDismiss = { disconnecting = false },
        )
    }
}

/** The connected account: whose it is, how many files came and when the last did. */
@Composable
private fun LinkCard(link: TalkLink, acting: Boolean, reconnect: () -> Unit, disconnect: () -> Unit) = SettingsCard {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Text(stringResource(R.string.talk_connected, link.name), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
        Text(talkFiles(link), color = LibraryColors.Muted, style = LibraryType.Caption)
        link.lastAddedAtMillis?.let {
            Text(stringResource(R.string.talk_last, DateUtils.getRelativeTimeSpanString(it).toString()), color = LibraryColors.Muted, style = LibraryType.Caption)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        TextButton(onClick = reconnect, enabled = !acting) { Text(stringResource(R.string.talk_reconnect), color = LibraryColors.OnBackground) }
        TextButton(onClick = disconnect, enabled = !acting) { Text(stringResource(R.string.talk_disconnect), color = LibraryColors.Error) }
    }
}

/** The invite waiting for Talk: opened there, or its QR code scanned by Talk on another phone, for 10 minutes. */
@Composable
private fun InviteCard(invite: TalkInvite, nowMillis: Long, acting: Boolean, open: () -> Unit, again: () -> Unit) = SettingsCard {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (invite.expired(nowMillis)) {
            Text(stringResource(R.string.talk_expired), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
            SecondaryButton(stringResource(R.string.talk_again), again, Modifier.padding(top = 8.dp), enabled = !acting)
            return@Column
        }
        Text(stringResource(R.string.talk_continue), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
        PrimaryButton(stringResource(R.string.talk_open), open, Modifier.padding(top = 8.dp))
        Text(stringResource(R.string.talk_continue_body), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        val qr = remember(invite.link) { qrBitmap(invite.link, 720).asImageBitmap() }
        Image(qr, stringResource(R.string.talk_code), Modifier.padding(vertical = 12.dp).size(240.dp).background(Color.White, RoundedCornerShape(8.dp)))
        val left = invite.secondsLeft(nowMillis)
        Text(stringResource(R.string.talk_countdown, left / 60, left % 60), color = LibraryColors.Muted, style = LibraryType.Caption)
    }
}

/** Backup's "Talk" row: the files kept, or what it is. */
@Composable
internal fun TalkRow(state: TalkState, open: () -> Unit) {
    HorizontalDivider(color = LibraryColors.Muted.copy(alpha = 0.2f))
    PageRow(stringResource(R.string.talk_title), state.link?.let { talkFiles(it) } ?: stringResource(R.string.talk_row_none), open)
}

@Composable
private fun talkFiles(link: TalkLink): String =
    if (link.files == 0) stringResource(R.string.talk_files_none)
    else pluralStringResource(R.plurals.talk_files, link.files, NumberFormat.getIntegerInstance().format(link.files))
